package com.guturner.longbox.server.common

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppConfigTest {
    /** The least a server can start with. */
    private val minimal = mapOf(
        "DATABASE_URL" to "jdbc:postgresql://db:5432/longbox",
        "DATABASE_USER" to "longbox",
        "DATABASE_PASSWORD" to "db-secret",
        "METRON_USERNAME" to "guy",
        "METRON_PASSWORD" to "metron-secret",
        "GOOGLE_CLIENT_IDS" to "android-client, web-client",
        "ALLOWED_GOOGLE_EMAILS" to "Guy@Example.com",
    )

    @Test
    fun testTheMinimalEnvironmentGivesSafeDefaults() {
        // When
        val config = AppConfig.fromEnvironment(minimal)

        // Then
        assertEquals(8080, config.port)
        assertEquals(DatabaseConfig("jdbc:postgresql://db:5432/longbox", "longbox", "db-secret"), config.database)
        assertEquals(MetronConfig("guy", "metron-secret", DEFAULT_USER_AGENT, requestsPerMinute = 18, requestsPerDay = 4_500), config.metron)
        assertNull(config.ebay)
        assertNull(config.comicVine)
        assertEquals(IntegrationsConfig(), config.integrations)
        assertEquals(listOf("android-client", "web-client"), config.auth.googleClientIds)
        assertEquals(listOf("guy@example.com"), config.auth.allowedEmails)
        assertEquals(emptyList(), config.allowedWebOrigins)
        assertTrue(config.behindProxy)
    }

    @Test
    fun testEverySettingIsRead() {
        // Given
        val env = minimal + mapOf(
            "PORT" to "9090",
            "METRON_USER_AGENT" to "Longbox/2.0",
            "METRON_REQUESTS_PER_MINUTE" to "10",
            "METRON_REQUESTS_PER_DAY" to "1000",
            "EBAY_CLIENT_ID" to "ebay-id",
            "EBAY_CLIENT_SECRET" to "ebay-secret",
            "EBAY_MARKETPLACE_ID" to "EBAY_GB",
            "EBAY_REQUESTS_PER_DAY" to "100",
            "EBAY_SANDBOX" to "true",
            "COMICVINE_API_KEY" to "cv-key",
            "COMICVINE_USER_AGENT" to "Longbox/cv",
            "WEB_ORIGINS" to "http://localhost:8081,https://longbox.example",
            "BEHIND_PROXY" to "false",
        )

        // When
        val config = AppConfig.fromEnvironment(env)

        // Then
        assertEquals(9090, config.port)
        assertEquals(MetronConfig("guy", "metron-secret", "Longbox/2.0", requestsPerMinute = 10, requestsPerDay = 1_000), config.metron)
        assertEquals(EbayConfig("ebay-id", "ebay-secret", "EBAY_GB", requestsPerDay = 100, sandbox = true), config.ebay)
        assertEquals(ComicVineConfig("cv-key", "Longbox/cv"), config.comicVine)
        assertEquals(listOf("http://localhost:8081", "https://longbox.example"), config.allowedWebOrigins)
        assertFalse(config.behindProxy)
    }

    @Test
    fun testNonsenseNumbersFallBackToTheDefaults() {
        // When
        val config = AppConfig.fromEnvironment(minimal + mapOf("PORT" to "eighty", "METRON_REQUESTS_PER_MINUTE" to "lots", "BEHIND_PROXY" to "yes"))

        // Then
        assertEquals(8080, config.port)
        assertEquals(18, config.metron.requestsPerMinute)
        assertTrue(config.behindProxy)
    }

    @Test
    fun testADockerSecretFileWinsOverTheVariable() {
        // Given: Docker secrets mount each secret as a file
        val dir = createTempDirectory("secrets").toFile()
        val secret = File(dir, "metron_password").apply { writeText("from-the-file\n") }

        // When
        val config = AppConfig.fromEnvironment(minimal + ("METRON_PASSWORD_FILE" to secret.path))

        // Then: read from the file, trailing newline trimmed
        assertEquals("from-the-file", config.metron.password)
        dir.deleteRecursively()
    }

    @Test
    fun testEbayNeedsBothItsKeys() {
        // When
        val idOnly = AppConfig.fromEnvironment(minimal + ("EBAY_CLIENT_ID" to "ebay-id"))
        val blankSecret = AppConfig.fromEnvironment(minimal + mapOf("EBAY_CLIENT_ID" to "ebay-id", "EBAY_CLIENT_SECRET" to " "))

        // Then: Price Check stays off rather than calling eBay with half a keyset
        assertNull(idOnly.ebay)
        assertNull(blankSecret.ebay)
    }

    @Test
    fun testEbayDefaultsToProductionUs() {
        // When
        val ebay = AppConfig.fromEnvironment(minimal + mapOf("EBAY_CLIENT_ID" to "ebay-id", "EBAY_CLIENT_SECRET" to "ebay-secret")).ebay!!

        // Then
        assertEquals("EBAY_US", ebay.marketplaceId)
        assertEquals(4_500, ebay.requestsPerDay)
        assertEquals("https://api.ebay.com/identity/v1/oauth2/token", ebay.tokenUrl)
        assertEquals("https://api.ebay.com/buy/browse/v1/", ebay.browseUrl)
        assertEquals("https://api.ebay.com/developer/analytics/v1_beta/", ebay.analyticsUrl)
    }

    @Test
    fun testTheEbaySandboxHasItsOwnHost() {
        // When
        val ebay = EbayConfig("id", "secret", "EBAY_US", 100, sandbox = true)

        // Then
        assertEquals("https://api.sandbox.ebay.com/identity/v1/oauth2/token", ebay.tokenUrl)
    }

    @Test
    fun testABlankComicVineKeyLeavesComicVineOff() {
        // When
        val config = AppConfig.fromEnvironment(minimal + ("COMICVINE_API_KEY" to ""))

        // Then
        assertNull(config.comicVine)
    }

    @Test
    fun testAMissingRequiredSettingNamesIt() {
        for (name in listOf("DATABASE_URL", "DATABASE_USER", "DATABASE_PASSWORD", "METRON_USERNAME", "METRON_PASSWORD")) {
            // When
            val error = assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(minimal - name) }

            // Then
            assertEquals("Missing required environment variable $name (or ${name}_FILE)", error.message)
        }
    }

    @Test
    fun testABlankRequiredSettingCountsAsMissing() {
        // When
        val error = assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(minimal + ("DATABASE_PASSWORD" to "  ")) }

        // Then
        assertEquals("Missing required environment variable DATABASE_PASSWORD (or DATABASE_PASSWORD_FILE)", error.message)
    }

    @Test
    fun testTheServerRefusesToStartOpenToEveryone() {
        // When
        val noClients = assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(minimal + ("GOOGLE_CLIENT_IDS" to " , ")) }
        val noEmails = assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(minimal - "ALLOWED_GOOGLE_EMAILS") }

        // Then
        assertEquals("GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET aren't both set, so nobody could sign in", noClients.message)
        assertEquals("ALLOWED_GOOGLE_EMAILS is empty; refusing to start an open server", noEmails.message)
    }

    @Test
    fun testSecretsNeverReachTheLog() {
        // Given
        val config = AppConfig.fromEnvironment(
            minimal + mapOf("EBAY_CLIENT_ID" to "ebay-id", "EBAY_CLIENT_SECRET" to "ebay-secret", "COMICVINE_API_KEY" to "cv-key"),
        )

        // When
        val logged = listOf(config.database, config.metron, config.ebay, config.comicVine).joinToString()

        // Then
        listOf("db-secret", "metron-secret", "ebay-secret", "cv-key").forEach { secret -> assertFalse(secret in logged, "$secret was logged") }
    }

    @Test
    fun testTheServersOwnGoogleClientIsAllItNeedsToSignPeopleIn() {
        // Given
        val withoutOldClients = minimal - "GOOGLE_CLIENT_IDS"

        // When
        val config = AppConfig.fromEnvironment(withoutOldClients + mapOf("GOOGLE_CLIENT_ID" to "web-client", "GOOGLE_CLIENT_SECRET" to "GOCSPX-s3cret"))

        // Then: tokens for that client are taken, and the secret stays out of the log
        assertEquals(GoogleClientConfig("web-client", "GOCSPX-s3cret"), config.auth.googleClient)
        assertEquals(listOf("web-client"), config.auth.googleClientIds)
        assertFalse("GOCSPX-s3cret" in config.toString())
    }

    @Test
    fun testAServerSetUpBeforeItNeededItsOwnGoogleClientStillStarts() {
        // When: an update arrived, with the settings as they were, and then with half of the new ones
        val before = AppConfig.fromEnvironment(minimal)
        val half = AppConfig.fromEnvironment(minimal + ("GOOGLE_CLIENT_ID" to "web-client"))

        // Then
        assertNull(before.auth.googleClient)
        assertNull(half.auth.googleClient)
        assertEquals(listOf("android-client", "web-client"), before.auth.googleClientIds)
    }

    @Test
    fun testThePublicAddressIsTakenAsGivenWithoutItsLastSlash() {
        // Then
        assertEquals("https://longbox.example.com", AppConfig.fromEnvironment(minimal + ("PUBLIC_URL" to "https://longbox.example.com/")).publicUrl)
        assertNull(AppConfig.fromEnvironment(minimal + ("PUBLIC_URL" to " ")).publicUrl)
    }
}
