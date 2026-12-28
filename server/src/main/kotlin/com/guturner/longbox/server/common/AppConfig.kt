package com.guturner.longbox.server.common

import java.io.File

/**
 * All secrets come from the environment (or a secrets manager that injects env vars),
 * never from source control. See docs/SECURITY.md, "Secrets".
 */
data class AppConfig(
    val port: Int,
    val database: DatabaseConfig,
    val metron: MetronConfig,
    /** Null when EBAY_CLIENT_ID / EBAY_CLIENT_SECRET aren't set: Price Check is then off (FEAT-42). */
    val ebay: EbayConfig?,
    /** Null when COMICVINE_API_KEY isn't set: ComicVine is then off, and Longbox falls back as configured (FEAT-45). */
    val comicVine: ComicVineConfig?,
    /** Which integration does each job, from INTEGRATIONS_FILE (FEAT-45). */
    val integrations: IntegrationsConfig,
    val auth: AuthConfig,
    val allowedWebOrigins: List<String>,
    /** Behind Cloud Run / Fly.io TLS terminates at the proxy; trust X-Forwarded-* only then. */
    val behindProxy: Boolean,
    /** The server's address, for signing in. Null takes it from each request, which works unless a proxy changes the Host header. */
    val publicUrl: String? = null,
) {
    companion object {
        fun fromEnvironment(env: Map<String, String> = System.getenv()): AppConfig {
            // Docker secrets convention: FOO_FILE=/run/secrets/foo takes precedence over FOO.
            fun secretOrEnv(name: String): String? = env["${name}_FILE"]?.let { File(it).readText().trim() } ?: env[name]

            fun required(name: String) = secretOrEnv(name)?.takeIf { it.isNotBlank() }
                ?: error("Missing required environment variable $name (or ${name}_FILE)")

            fun list(name: String) = env[name].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

            val googleClient = secretOrEnv("GOOGLE_CLIENT_ID")?.takeIf { it.isNotBlank() }?.let { id ->
                secretOrEnv("GOOGLE_CLIENT_SECRET")?.takeIf { it.isNotBlank() }?.let { secret -> GoogleClientConfig(id, secret) }
            }

            return AppConfig(
                port = env["PORT"]?.toIntOrNull() ?: 8080,
                database = DatabaseConfig(
                    jdbcUrl = required("DATABASE_URL"),
                    username = required("DATABASE_USER"),
                    password = required("DATABASE_PASSWORD"),
                ),
                metron = MetronConfig(
                    username = required("METRON_USERNAME"),
                    password = required("METRON_PASSWORD"),
                    userAgent = env["METRON_USER_AGENT"] ?: DEFAULT_USER_AGENT,
                    // Metron's published limits are 20/min and 5,000/day. Stay under both.
                    requestsPerMinute = env["METRON_REQUESTS_PER_MINUTE"]?.toIntOrNull() ?: 18,
                    requestsPerDay = env["METRON_REQUESTS_PER_DAY"]?.toIntOrNull() ?: 4_500,
                ),
                ebay = run {
                    val clientId = secretOrEnv("EBAY_CLIENT_ID")?.takeIf { it.isNotBlank() }
                    val clientSecret = secretOrEnv("EBAY_CLIENT_SECRET")?.takeIf { it.isNotBlank() }
                    if (clientId == null || clientSecret == null) {
                        null
                    } else {
                        EbayConfig(
                            clientId = clientId,
                            clientSecret = clientSecret,
                            marketplaceId = env["EBAY_MARKETPLACE_ID"] ?: "EBAY_US",
                            // eBay's default Browse limit is 5,000 calls a day. Stay under it.
                            requestsPerDay = env["EBAY_REQUESTS_PER_DAY"]?.toIntOrNull() ?: 4_500,
                            sandbox = env["EBAY_SANDBOX"]?.toBooleanStrictOrNull() ?: false,
                        )
                    }
                },
                comicVine = secretOrEnv("COMICVINE_API_KEY")?.takeIf { it.isNotBlank() }?.let { apiKey ->
                    ComicVineConfig(apiKey = apiKey, userAgent = env["COMICVINE_USER_AGENT"] ?: DEFAULT_USER_AGENT)
                },
                integrations = IntegrationsConfig.fromEnvironment(env),
                auth = AuthConfig(
                    googleClientIds = (listOfNotNull(googleClient?.clientId) + list("GOOGLE_CLIENT_IDS")).distinct()
                        .ifEmpty { error("GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET aren't both set, so nobody could sign in") },
                    allowedEmails = list("ALLOWED_GOOGLE_EMAILS").map { it.lowercase() }
                        .ifEmpty { error("ALLOWED_GOOGLE_EMAILS is empty; refusing to start an open server") },
                    googleClient = googleClient,
                ),
                allowedWebOrigins = list("WEB_ORIGINS"),
                behindProxy = env["BEHIND_PROXY"]?.toBooleanStrictOrNull() ?: true,
                publicUrl = env["PUBLIC_URL"]?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() },
            )
        }
    }
}

data class DatabaseConfig(
    val jdbcUrl: String,
    val username: String,
    val password: String,
) {
    override fun toString() = "DatabaseConfig(jdbcUrl=$jdbcUrl, username=$username, password=***)"
}

data class MetronConfig(
    val username: String,
    val password: String,
    val userAgent: String,
    val requestsPerMinute: Int,
    val requestsPerDay: Int,
) {
    override fun toString() = "MetronConfig(username=$username, password=***, userAgent=$userAgent)"
}

/** eBay Browse API keys (FEAT-42). Production unless [sandbox]; the sandbox has its own keyset and fake listings. */
data class EbayConfig(
    val clientId: String,
    val clientSecret: String,
    val marketplaceId: String,
    val requestsPerDay: Int,
    val sandbox: Boolean = false,
    /** eBay's API root. Only tests change it, to a stand-in on this machine. */
    private val baseUrl: String = if (sandbox) "https://api.sandbox.ebay.com" else "https://api.ebay.com",
) {
    val tokenUrl: String get() = "$baseUrl/identity/v1/oauth2/token"
    val browseUrl: String get() = "$baseUrl/buy/browse/v1/"

    /** The Developer Analytics API, which says how much of each call limit is spent (FEAT-40). */
    val analyticsUrl: String get() = "$baseUrl/developer/analytics/v1_beta/"

    override fun toString() = "EbayConfig(clientId=$clientId, clientSecret=***, marketplaceId=$marketplaceId, sandbox=$sandbox)"
}

/**
 * ComicVine API key (FEAT-45). The API is for non-commercial use, at 200 requests per resource per hour; how
 * much of that Longbox spends is set in `integrations.yml` (providers.comicvine).
 */
data class ComicVineConfig(
    val apiKey: String,
    val userAgent: String,
) {
    override fun toString() = "ComicVineConfig(apiKey=***, userAgent=$userAgent)"
}

/** Who Longbox says it is to outside APIs, which ask clients to identify themselves. */
const val DEFAULT_USER_AGENT = "Longbox/0.1 (github.com/guturner)"

/** The server's own OAuth client, of type "Web application", from its owner's Google Cloud project (FIX-103). */
data class GoogleClientConfig(
    val clientId: String,
    val clientSecret: String,
) {
    override fun toString() = "GoogleClientConfig(clientId=$clientId, clientSecret=***)"
}

data class AuthConfig(
    /** Every OAuth client id whose ID tokens we accept as `aud`: the server's own, and those of apps from before FIX-103. */
    val googleClientIds: List<String>,
    /** Single-user deployment: only these verified Google accounts may sign in. */
    val allowedEmails: List<String>,
    val accessTokenTtlSeconds: Long = 15 * 60,
    val refreshTokenTtlSeconds: Long = 60L * 60 * 24 * 60,
    /**
     * How long after its first use a refresh token may be presented again without counting as a replay
     * (FIX-66): long enough for requests one client already had in flight, short enough to leave a thief
     * little room.
     */
    val refreshReuseGraceSeconds: Long = 30,
    /** Null until GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET are set: nobody new can sign in, but those who are stay so. */
    val googleClient: GoogleClientConfig? = null,
)
