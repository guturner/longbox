package com.guturner.longbox.server.common

import com.guturner.longbox.domain.common.IntegrationId
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
            "providers:\n  comicvine: { limits: { hourly: 1 } }" to "providers.comicvine.limits must be a single value",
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
}
