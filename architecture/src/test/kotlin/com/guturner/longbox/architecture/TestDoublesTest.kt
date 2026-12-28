package com.guturner.longbox.architecture

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Longbox tests what its code does, not which calls it makes, so what a test stands in for is faked rather than mocked
 * (see "How Longbox is tested" in CONTRIBUTING.md). Tests aren't in the imported classes, so their source is read.
 */
class TestDoublesTest {

    private val root = File(checkNotNull(System.getProperty("longbox.testSources")))

    /** Every module's test and test fixture sources. */
    private val sources: Map<File, String> = root.walkTopDown()
        .onEnter { it.name !in setOf("build", "node_modules") && !it.name.startsWith(".") }
        .filter { it.extension == "kt" && TEST_SOURCE_SET.containsMatchIn(it.relativeTo(root).invariantSeparatorsPath) }
        .associateWith { it.readText() }

    private fun sourcesWith(pattern: Regex) = sources.filterValues { pattern.containsMatchIn(it) }.keys.map { it.name }

    @Test
    fun testEveryModulesTestsAreRead() {
        // Then: a moved source set fails here instead of passing every rule on nothing
        val modules = sources.keys.map { it.relativeTo(root).invariantSeparatorsPath.substringBefore("/src/") }.toSet()
        listOf("server", "shared/domain", "shared/data", "shared/presentation", "shared/ui", "shared/testing", "androidApp", "e2e").forEach {
            assertTrue(it in modules, it)
        }
    }

    @Test
    fun testNothingIsMocked() {
        assertEquals(emptyList(), sourcesWith(Regex("""^import (io\.mockk|org\.mockito|org\.easymock|dev\.mokkery)\b""", RegexOption.MULTILINE)), "use a fake")
        assertEquals(emptyList(), sourcesWith(Regex("""\b(class|object) Mock\w*""")), "a working stand-in is a Fake")
    }

    @Test
    fun testEveryFakeStoreIsHeldToTheRealStoresContract() {
        // Given
        val fakes = sources.values.flatMap { text -> Regex("""\bclass Fake(\w+Store)\b""").findAll(text).map { it.groupValues[1] } }.toSet()
        val onRealStores = contractsRunBy(Regex("""\bclass Jdbc\w+Test\b[^{]*\b(\w+StoreContract)\b"""))

        // Then: one contract, run on both
        assertTrue(fakes.isNotEmpty())
        val unproven = fakes.filterNot { store ->
            contractsRunBy(Regex("""\bclass Fake${store}Test\b[^{]*\b(\w+StoreContract)\b""")).any { it in onRealStores }
        }
        assertEquals(emptyList(), unproven, "a fake store nothing proves behaves like the real one")
    }

    @Test
    fun testEveryFakeOfAClientRepositoryUnderContractIsHeldToIt() {
        // Given: each client repository with a contract in :shared:testing
        val repositories = sources.keys.map { it.name }.mapNotNull { Regex("""(\w+Repository)Contract\.kt""").matchEntire(it)?.groupValues?.get(1) }
        assertTrue(repositories.containsAll(CLIENT_REPOSITORIES_UNDER_CONTRACT), "found only $repositories")

        repositories.forEach { repository ->
            // Given: its fakes, whatever they're called, and the test classes that run the contract
            val fakes = sources.values.flatMap { text ->
                Regex("""\bclass (Fake\w+)\b(?:\([^{]*?\))?\s*:[^{]*\b$repository\b""").findAll(text).map { it.groupValues[1] }
            }.toSet()
            val underContract = sources.filterValues { Regex("""\bclass \w+Test : ${repository}Contract\(""").containsMatchIn(it) }

            // Then
            assertTrue(underContract.keys.any { it.relativeTo(root).invariantSeparatorsPath.startsWith("e2e/") }, "the real $repository isn't under contract")
            assertTrue(fakes.isNotEmpty(), "found no fake of $repository")
            val unproven = fakes.filterNot { fake -> underContract.values.any { "$fake(" in it } }
            assertEquals(emptyList(), unproven, "a fake $repository nothing proves behaves like the real one: use the one in :shared:testing")
        }
    }

    @Test
    fun testRouteTestsAskTheWholeServer() {
        // Given: tests of routes are the server's integration tests, on Application.module and a real Postgres
        val routeTests = sources.filterKeys { it.name.endsWith("RoutesTest.kt") }

        // Then
        assertTrue(routeTests.isNotEmpty())
        assertEquals(emptyList(), routeTests.filterValues { "longboxServer" !in it }.keys.map { it.name }, "use longboxServer")
        assertEquals(emptyList(), routeTests.filterValues { Regex("""\bFake\w+Store\b|\btestApplication\b""").containsMatchIn(it) }.keys.map { it.name })
    }

    /** The contracts of the test classes [declaration] matches, from its first group. */
    private fun contractsRunBy(declaration: Regex): Set<String> = sources.values.flatMap { text -> declaration.findAll(text).map { it.groupValues[1] } }.toSet()

    private companion object {
        /** So a contract that's moved or renamed fails here instead of passing the rule on nothing. */
        val CLIENT_REPOSITORIES_UNDER_CONTRACT =
            setOf("ContainerRepository", "UserStoryArcRepository", "PullListRepository", "ComicBookCollectionRepository")

        /** Test source sets, and `:shared:testing`, which is test code all through. */
        val TEST_SOURCE_SET = Regex("""/src/(test|testFixtures|\w+Test)/|^shared/testing/src/""")
    }
}
