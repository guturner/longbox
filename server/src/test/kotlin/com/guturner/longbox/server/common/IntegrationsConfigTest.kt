package com.guturner.longbox.server.common

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntegrationsConfigTest {

    private val comicVine = IntegrationId.COMICVINE
    private val metron = IntegrationId.METRON

    @Test
    fun testTheShippedExample() {
        // Given
        val yaml =
            """
            # Which integration does each job.
            providers:
              metron:    { enabled: true }
              comicvine: { enabled: true, requestsPerHour: 150, backgroundRequestsPerHour: 100 }
              ebay:      { enabled: false }
            capabilities:
              catalog:        [metron]
              storyArcs:      [comicvine, metron]
              issueSummaries:
                - comicvine
                - metron
              marketplace:    [ebay]
            """.trimIndent()

        // When
        val config = IntegrationsConfig.parse(yaml)

        // Then
        assertEquals(listOf(comicVine, metron), config.providersFor(Capability.STORY_ARCS))
        assertEquals(listOf(comicVine, metron), config.providersFor(Capability.ISSUE_SUMMARIES))
        assertEquals(150, config.settings(comicVine).int("requestsPerHour"))
        assertEquals(100, config.settings(comicVine).int("backgroundRequestsPerHour"))
        assertEquals(emptyList(), config.providersFor(Capability.MARKETPLACE), "ebay is disabled, so nothing does marketplace")
        assertFalse(config.isEnabled(IntegrationId.EBAY))
    }

    @Test
    fun testWithoutAFileEverythingIsMetronAsBefore() {
        // Given / When
        val config = IntegrationsConfig.fromEnvironment(emptyMap())

        // Then
        assertEquals(listOf(metron), config.providersFor(Capability.STORY_ARCS))
        assertEquals(listOf(metron), config.providersFor(Capability.ISSUE_SUMMARIES))
        assertEquals(listOf(IntegrationId.EBAY), config.providersFor(Capability.MARKETPLACE))
        assertTrue(config.isEnabled(comicVine), "an unlisted provider is on, but no capability uses it")
    }

    @Test
    fun testUnlistedCapabilitiesKeepTheirDefaults() {
        // Given / When
        val config = IntegrationsConfig.parse("capabilities:\n  storyArcs: [comicvine]\n")

        // Then
        assertEquals(listOf(comicVine), config.providersFor(Capability.STORY_ARCS))
        assertEquals(listOf(metron), config.providersFor(Capability.ISSUE_SUMMARIES))
    }

    @Test
    fun testAnEmptyListOrNothingSwitchesACapabilityOff() {
        // Given / When
        val config = IntegrationsConfig.parse("capabilities:\n  storyArcs: []\n  issueSummaries:\n")

        // Then
        assertEquals(emptyList(), config.providersFor(Capability.STORY_ARCS))
        assertEquals(emptyList(), config.providersFor(Capability.ISSUE_SUMMARIES))
    }

    @Test
    fun testASingleNameIsAListOfOne() {
        assertEquals(listOf(comicVine), IntegrationsConfig.parse("capabilities:\n  storyArcs: comicvine\n").providersFor(Capability.STORY_ARCS))
    }

    @Test
    fun testAProviderWithNoBlockIsEnabled() {
        val config = IntegrationsConfig.parse("providers:\n  comicvine:\n")

        assertTrue(config.isEnabled(comicVine))
        assertEquals(ProviderSettings(), config.settings(comicVine))
    }

    @Test
    fun testAnEmptyFileIsTheDefaults() {
        assertEquals(IntegrationsConfig(), IntegrationsConfig.parse(""))
        assertEquals(IntegrationsConfig(), IntegrationsConfig.parse("# nothing yet\n"))
    }

    @Test
    fun testMistakesAreNamed() {
        val mistakes = mapOf(
            "providers: [metron]" to "providers must be a set of name: value pairs",
            "- metron" to "the file must be a set of name: value pairs",
            "integrations:\n  metron: {}" to "Unknown section \"integrations\"",
            "capabilities:\n  arcs: [metron]" to "Unknown capability \"arcs\"",
            "capabilities:\n  storyArcs: [Comic Vine]" to "\"Comic Vine\" isn't a provider name",
            "capabilities:\n  storyArcs: [metron, metron]" to "capabilities.storyArcs lists a provider twice",
            "capabilities:\n  storyArcs: { metron: 1 }" to "capabilities.storyArcs must be a list of providers",
            "capabilities:\n  storyArcs: [[metron]]" to "isn't a provider name",
            "providers:\n  comicvine: { enabled: maybe }" to "providers.comicvine.enabled must be true or false",
            "providers:\n  comicvine: { pacing: { hourly: 1 } }" to "providers.comicvine.pacing must be a single value",
            "providers:\n  comicvine: { pacing: [1, 2] }" to "providers.comicvine.pacing must be a single value",
            "providers:\n  1: {}" to "providers must be a set of name: value pairs",
            "providers:\n  comicvine: { limits: { hourly: 1 } }" to "providers.comicvine.limits.hourly must be a set of name: value pairs",
            "providers:\n  ComicVine: {}" to "\"ComicVine\" isn't a provider name",
            "providers: {\n" to "isn't valid YAML",
        )
        mistakes.forEach { (yaml, message) ->
            val error = assertFailsWith<IntegrationsConfigException>(yaml) { IntegrationsConfig.parse(yaml) }
            assertTrue(error.message!!.contains(message), "\"${error.message}\" should say $message")
        }
    }

    @Test
    fun testANumberSettingMustBeANumber() {
        val config = IntegrationsConfig.parse("providers:\n  comicvine: { requestsPerHour: lots }\n")

        val error = assertFailsWith<IntegrationsConfigException> { config.settings(comicVine).int("requestsPerHour") }
        assertEquals("requestsPerHour must be a whole number, not \"lots\"", error.message)
    }

    @Test
    fun testTheFileNamedByIntegrationsFile() {
        // Given
        val file = File.createTempFile("integrations", ".yml").apply {
            deleteOnExit()
            writeText("capabilities:\n  storyArcs: [comicvine, metron]\n")
        }

        // When
        val config = IntegrationsConfig.fromEnvironment(mapOf("INTEGRATIONS_FILE" to file.path))

        // Then
        assertEquals(listOf(comicVine, metron), config.providersFor(Capability.STORY_ARCS))
    }

    @Test
    fun testAMissingFileStopsTheServer() {
        val env = mapOf("INTEGRATIONS_FILE" to "/nowhere/integrations.yml")
        val error = assertFailsWith<IntegrationsConfigException> { IntegrationsConfig.fromEnvironment(env) }

        assertEquals("INTEGRATIONS_FILE points at /nowhere/integrations.yml, which doesn't exist", error.message)
    }

    @Test
    fun testABlankIntegrationsFileIsTheDefaults() {
        assertEquals(IntegrationsConfig(), IntegrationsConfig.fromEnvironment(mapOf("INTEGRATIONS_FILE" to " ")))
    }

    @Test
    fun testLimitsAreReadForEachProvider() {
        // Given (FEAT-40)
        val yaml =
            """
            providers:
              metron:
                limits:
                  burst:     { requests: 20, per: minute, warnAt: 80%, blockAt: 90% }
                  sustained: { requests: 5000, per: day, warnAt: 3000, blockAt: 4500 }
              comicvine:
                backgroundRequestsPerHour: 100
                limits:
                  hourly: { requests: 200, per: 3600, perResource: true }
            """.trimIndent()

        // When
        val config = IntegrationsConfig.parse(yaml)

        // Then: shares round down; left out, warn is 75% and block 90%
        assertEquals(
            listOf(ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18), ApiLimit("sustained", 5_000, 86_400, warnAt = 3_000, blockAt = 4_500)),
            config.settings(metron).limits,
        )
        assertEquals(listOf(ApiLimit("hourly", 200, 3_600, warnAt = 150, blockAt = 180, perResource = true)), config.settings(comicVine).limits)
        assertEquals(100, config.settings(comicVine).int("backgroundRequestsPerHour"))
        assertNull(config.settings(IntegrationId.EBAY).limits, "left out: Longbox's defaults apply")
    }

    @Test
    fun testMistakesInLimitsNameTheSetting() {
        val mistakes = mapOf(
            "burst:" to "providers.metron.limits.burst.requests must be a whole number above 0",
            "burst: { requests: 0, per: minute }" to "providers.metron.limits.burst.requests must be a whole number above 0",
            "burst: { requests: 20 }" to "providers.metron.limits.burst.per must be second, minute, hour, day",
            "burst: { requests: 20, per: 0 }" to "providers.metron.limits.burst.per must be second, minute, hour, day",
            "burst: { requests: 20, per: minute, warnAt: [1] }" to "providers.metron.limits.burst.warnAt must be a share like 90%",
            "burst: { per: minute }" to "providers.metron.limits.burst.requests must be a whole number above 0",
            "burst: { requests: 20, per: fortnight }" to "providers.metron.limits.burst.per must be second, minute, hour, day",
            "burst: { requests: 20, per: minute, blockAt: 25 }" to "providers.metron.limits.burst.blockAt must be 1 to its requests (20)",
            "burst: { requests: 20, per: minute, warnAt: 19, blockAt: 18 }" to "providers.metron.limits.burst.warnAt must be 1 to its blockAt (18)",
            "burst: { requests: 20, per: minute, blockAt: 150% }" to "providers.metron.limits.burst.blockAt must be a share like 90%",
            "burst: { requests: 20, per: minute, blockAt: lots }" to "providers.metron.limits.burst.blockAt must be a share like 90%",
            "burst: { requests: 20, per: minute, perResource: yes please }" to "providers.metron.limits.burst.perResource must be true or false",
            "burst: { requests: 20, per: minute, every: 1 }" to "providers.metron.limits.burst has an unknown setting \"every\"",
            "{}" to "providers.metron.limits needs at least one limit",
        )
        mistakes.forEach { (limits, message) ->
            val yaml = "providers:\n  metron:\n    limits:\n      $limits\n"
            val error = assertFailsWith<IntegrationsConfigException>(yaml) { IntegrationsConfig.parse(yaml) }
            assertTrue(error.message!!.contains(message), "\"${error.message}\" should say $message")
        }
    }

    @Test
    fun testTheShippedFilesParse() {
        // Then: both deploy setups' files, with their limits
        listOf("../deploy/local/integrations.yml", "../deploy/synology/integrations.yml").map(::File).filter { it.isFile }.forEach { file ->
            val config = IntegrationsConfig.parse(file.readText())
            assertEquals(listOf("burst", "sustained"), config.settings(metron).limits?.map { it.key }, file.path)
            assertEquals(listOf("hourly"), config.settings(comicVine).limits?.map { it.key }, file.path)
            assertEquals(listOf("daily"), config.settings(IntegrationId.EBAY).limits?.map { it.key }, file.path)
        }
    }
}
