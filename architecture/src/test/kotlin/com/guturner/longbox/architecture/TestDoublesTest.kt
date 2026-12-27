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
        listOf("server", "shared/domain", "shared/data", "shared/presentation", "shared/ui", "androidApp", "e2e").forEach { assertTrue(it in modules, it) }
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

    /** The contracts of the test classes [declaration] matches, from its first group. */
    private fun contractsRunBy(declaration: Regex): Set<String> = sources.values.flatMap { text -> declaration.findAll(text).map { it.groupValues[1] } }.toSet()

    private companion object {
        val TEST_SOURCE_SET = Regex("""/src/(test|testFixtures|\w+Test)/""")
    }
}
