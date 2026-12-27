package com.guturner.longbox.server

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.server.common.AppConfig
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.common.Capability
import com.guturner.longbox.server.common.ComicVineConfig
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.DatabaseConfig
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.IntegrationsConfigException
import com.guturner.longbox.server.common.MetronConfig
import org.postgresql.ds.PGSimpleDataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class IntegrationsTest {

    /** Building wires clients only; nothing connects, so the database is never opened. */
    private val db = Database(PGSimpleDataSource())

    private fun config(
        yaml: String = "",
        comicVineKey: Boolean = true,
        ebayKeys: Boolean = true,
    ) = AppConfig(
        port = 8080,
        database = DatabaseConfig("jdbc:postgresql://nowhere/longbox", "longbox", "secret"),
        metron = MetronConfig("guy", "s3cret", "Longbox/1.0 (test)", requestsPerMinute = 18, requestsPerDay = 4_500),
        ebay = if (ebayKeys) EbayConfig("Guy-Longbox-PRD-abc", "PRD-s3cret", "EBAY_US", requestsPerDay = 4_500) else null,
        comicVine = if (comicVineKey) ComicVineConfig("key", "Longbox/1.0 (test)") else null,
        integrations = IntegrationsConfig.parse(yaml),
        auth = AuthConfig(listOf("client"), listOf("guy@example.com")),
        allowedWebOrigins = emptyList(),
        behindProxy = false,
    )

    private val recommended =
        """
        providers:
          comicvine: { enabled: true, backgroundRequestsPerHour: 120 }
        capabilities:
          storyArcs:      [comicvine, metron]
          issueSummaries: [comicvine, metron]
        """.trimIndent()

    @Test
    fun testWithoutAFileItsMetronAndEbayAsBefore() {
        // When
        val integrations = Integrations.build(config(), db)

        // Then: ComicVine has a key but no job; the refresh runs at Metron's pace, to give older issues their characters (FEAT-49)
        assertEquals(listOf(IntegrationId.METRON), integrations.enrichComicBooks.providers.map { it.source })
        assertEquals(IntegrationId.METRON, integrations.storyArcHome)
        assertNotNull(integrations.marketplace)
        assertNotNull(integrations.sellerCheck)
        assertEquals(Integrations.METRON_BACKGROUND_PAUSE, integrations.refreshPause)
    }

    @Test
    fun testComicVineFirstWithMetronToFallBackOn() {
        // When
        val integrations = Integrations.build(config(recommended), db)

        // Then: a lookup every 30 seconds is 120 an hour
        assertEquals(listOf(IntegrationId.COMICVINE, IntegrationId.METRON), integrations.enrichComicBooks.providers.map { it.source })
        assertEquals(IntegrationId.COMICVINE, integrations.storyArcHome)
        assertEquals(30.seconds, integrations.refreshPause)
    }

    @Test
    fun testComicVineWithoutAKeyIsSkipped() {
        // When
        val integrations = Integrations.build(config(recommended, comicVineKey = false), db)

        // Then
        assertEquals(listOf(IntegrationId.METRON), integrations.enrichComicBooks.providers.map { it.source })
        assertEquals(IntegrationId.METRON, integrations.storyArcHome)
        assertEquals(Integrations.METRON_BACKGROUND_PAUSE, integrations.refreshPause)
    }

    @Test
    fun testADisabledProviderIsSkipped() {
        // Given: both switched off, though they have keys and are listed
        val yaml =
            """
            providers:
              ebay:      { enabled: false }
              comicvine: { enabled: false }
            capabilities:
              storyArcs:      [comicvine, metron]
              issueSummaries: [comicvine, metron]
            """.trimIndent()

        // When
        val integrations = Integrations.build(config(yaml), db)

        // Then
        assertNull(integrations.marketplace)
        assertNull(integrations.sellerCheck)
        assertEquals(listOf(IntegrationId.METRON), integrations.enrichComicBooks.providers.map { it.source })
        assertEquals(IntegrationId.METRON, integrations.storyArcHome)
        assertEquals(Integrations.METRON_BACKGROUND_PAUSE, integrations.refreshPause)
    }

    @Test
    fun testEbayWithoutKeysIsSkipped() {
        assertNull(Integrations.build(config(ebayKeys = false), db).marketplace)
    }

    @Test
    fun testStoryArcsOffLeavesNoHome() {
        // When
        val integrations = Integrations.build(config("capabilities:\n  storyArcs: []\n"), db)

        // Then
        assertNull(integrations.storyArcHome)
    }

    @Test
    fun testCharactersCanComeFromComicVine() {
        // Given (FEAT-49)
        val yaml = "capabilities:\n  characters: [comicvine, metron]\n  storyArcs: [metron]\n  issueSummaries: [metron]\n"

        // When
        val integrations = Integrations.build(config(yaml), db)

        // Then: ComicVine is asked, so the refresh runs at its pace
        assertEquals(listOf(IntegrationId.METRON, IntegrationId.COMICVINE), integrations.enrichComicBooks.providers.map { it.source })
        assertEquals(30.seconds, integrations.refreshPause)
    }

    @Test
    fun testCharactersOffWithoutComicVineMeansNoRefresh() {
        // When
        val integrations = Integrations.build(config("capabilities:\n  characters: []\n"), db)

        // Then: Metron's details all come with its issues, so there's nothing to fill in
        assertNull(integrations.refreshPause)
    }

    @Test
    fun testNoBackgroundBudgetMeansNoRefresh() {
        assertNull(Integrations.build(config(recommended.replace("backgroundRequestsPerHour: 120", "backgroundRequestsPerHour: 0")), db).refreshPause)
    }

    @Test
    fun testMistakesInTheFileStopTheServer() {
        val mistakes = mapOf(
            "providers:\n  marvel: {}" to "providers names \"marvel\", which Longbox doesn't know; known: metron, comicvine, ebay",
            "capabilities:\n  storyArcs: [gcd]" to "capabilities.storyArcs names \"gcd\"",
            "capabilities:\n  storyArcs: [ebay]" to "ebay can't do storyArcs; providers that can: metron, comicvine",
            "capabilities:\n  catalog: [comicvine]" to "comicvine can't do catalog; providers that can: metron",
            "capabilities:\n  characters: [ebay]" to "ebay can't do characters; providers that can: metron, comicvine",
            "capabilities:\n  catalog: []" to "capabilities.catalog needs an enabled provider",
            "providers:\n  metron: { enabled: false }" to "capabilities.catalog needs an enabled provider",
        )
        mistakes.forEach { (yaml, message) ->
            val error = assertFailsWith<IntegrationsConfigException>(yaml) { Integrations.build(config(yaml), db) }
            assertTrue(error.message!!.contains(message), "\"${error.message}\" should say $message")
        }
    }

    @Test
    fun testEveryCapabilityHasAProvider() {
        Capability.entries.forEach { capability ->
            assertTrue(Integrations.Provider.entries.any { capability in it.capabilities }, "nothing can do ${capability.key}")
        }
        assertEquals(Integrations.Provider.COMICVINE, Integrations.Provider.of(IntegrationId.COMICVINE))
        assertNull(Integrations.Provider.of(IntegrationId("gcd")))
    }

    @Test
    fun testEveryBuiltProviderIsMonitoredWithItsLimits() {
        // When (FEAT-40): no limits in the file, so the published ones, blocking where the older settings said
        val monitored = Integrations.build(config(recommended), db).apiUsage.monitored.associateBy { it.id }

        // Then
        assertEquals(setOf(IntegrationId.METRON, IntegrationId.COMICVINE, IntegrationId.EBAY), monitored.keys)
        assertEquals(listOf("burst" to 18, "sustained" to 4_500), monitored.getValue(IntegrationId.METRON).limits.map { it.key to it.blockAt })
        assertEquals(listOf(20, 5_000), monitored.getValue(IntegrationId.METRON).limits.map { it.requests })
        assertEquals(listOf("hourly" to 180), monitored.getValue(IntegrationId.COMICVINE).limits.map { it.key to it.blockAt })
        assertTrue(monitored.getValue(IntegrationId.COMICVINE).limits.single().perResource)
        assertEquals(listOf("issue", "story_arc", "story_arcs"), monitored.getValue(IntegrationId.COMICVINE).resources)
        assertEquals(listOf("daily" to 4_500), monitored.getValue(IntegrationId.EBAY).limits.map { it.key to it.blockAt })
        // Metron and eBay report their own counts; ComicVine can't
        assertTrue(monitored.getValue(IntegrationId.METRON).reporter != null)
        assertTrue(monitored.getValue(IntegrationId.EBAY).reporter != null)
        assertNull(monitored.getValue(IntegrationId.COMICVINE).reporter)
    }

    @Test
    fun testLimitsInTheFileReplaceTheDefaults() {
        // Given
        val yaml =
            """
            providers:
              comicvine:
                limits:
                  hourly: { requests: 200, per: hour, perResource: true, blockAt: 150 }
              metron:
                limits:
                  burst: { requests: 20, per: minute, blockAt: 10 }
            capabilities:
              storyArcs: [comicvine, metron]
            """.trimIndent()

        // When
        val integrations = Integrations.build(config(yaml), db)
        val monitored = integrations.apiUsage.monitored.associateBy { it.id }

        // Then: and ComicVine's budget follows its limit, so the background share must fit it
        assertEquals(listOf("burst" to 10), monitored.getValue(IntegrationId.METRON).limits.map { it.key to it.blockAt })
        assertEquals(150, monitored.getValue(IntegrationId.COMICVINE).limits.single().blockAt)
        assertEquals(30.seconds, integrations.refreshPause)
    }

    @Test
    fun testOnlyBuiltProvidersAreMonitored() {
        // When
        val monitored = Integrations.build(config(comicVineKey = false, ebayKeys = false), db).apiUsage.monitored

        // Then
        assertEquals(listOf(IntegrationId.METRON), monitored.map { it.id })
    }

    @Test
    fun testOlderSettingsAboveAPublishedLimitStopAtIt() {
        // Given: METRON_REQUESTS_PER_MINUTE set higher than Metron allows
        val published = Integrations.Provider.METRON.published.first()

        // When
        val limit = published.limit(blockAt = 30)

        // Then
        assertEquals(20, limit.blockAt)
        assertEquals(15, limit.warnAt)
    }

    @Test
    fun testDiagnosticsSayWhichProvidersAreReadyAndNothingOfTheirKeys() {
        // Given: ComicVine without its key, eBay switched off
        val yaml = recommended.replace("providers:", "providers:\n  ebay: { enabled: false }")

        // When
        val diagnostics = Integrations.build(config(yaml, comicVineKey = false), db).diagnose()

        // Then
        assertEquals(
            listOf(
                IntegrationId.METRON to IntegrationStatus.READY,
                IntegrationId.COMICVINE to IntegrationStatus.NO_KEYS,
                IntegrationId.EBAY to IntegrationStatus.OFF,
            ),
            diagnostics.map { it.id to it.status },
        )
        assertEquals(listOf(listOf("catalog", "storyArcs", "issueSummaries", "characters"), emptyList(), emptyList()), diagnostics.map { it.jobs })
    }
}
