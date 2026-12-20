package com.guturner.longbox.server.common

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import java.io.File

/** A job an integration can do for Longbox (FEAT-45); [key] is its name in `integrations.yml`. */
enum class Capability(val key: String) {
    /** Barcode lookups, issues, new releases, and publisher and series search. */
    CATALOG("catalog"),
    STORY_ARCS("storyArcs"),
    ISSUE_SUMMARIES("issueSummaries"),

    /** Who appears in each issue (FEAT-49). */
    CHARACTERS("characters"),
    MARKETPLACE("marketplace"),
}

/**
 * One provider's block in `integrations.yml`: whether it's on, any settings of its own, and its rate [limits]
 * (FEAT-40), null when the file leaves them out and Longbox's defaults for the provider apply.
 */
data class ProviderSettings(
    val enabled: Boolean = true,
    val settings: Map<String, String> = emptyMap(),
    val limits: List<ApiLimit>? = null,
) {
    fun int(name: String): Int? = settings[name]?.let { it.toIntOrNull() ?: throw IntegrationsConfigException("$name must be a whole number, not \"$it\"") }
}

class IntegrationsConfigException(message: String) : IllegalArgumentException(message)

/**
 * Which integrations are on and which one does each job (FEAT-45), from `integrations.yml`:
 * ```yaml
 * providers:
 *   comicvine:
 *     enabled: true
 *     limits:                          # the provider's published limits, and where Longbox warns and stops (FEAT-40)
 *       hourly: { requests: 200, per: hour, perResource: true, warnAt: 75%, blockAt: 90% }
 * capabilities:
 *   storyArcs: [comicvine, metron]   # first one with an answer wins
 * ```
 * Secrets never go in this file: keys stay in Docker secrets or environment variables.
 */
data class IntegrationsConfig(
    val providers: Map<IntegrationId, ProviderSettings> = emptyMap(),
    val capabilities: Map<Capability, List<IntegrationId>> = DEFAULT_CAPABILITIES,
) {
    /** Unlisted providers are on: listing one under a capability is what puts it to work. */
    fun isEnabled(id: IntegrationId): Boolean = providers[id]?.enabled ?: true

    fun settings(id: IntegrationId): ProviderSettings = providers[id] ?: ProviderSettings()

    /** The enabled providers for [capability], in the order to ask them. Empty means the capability is off. */
    fun providersFor(capability: Capability): List<IntegrationId> = capabilities[capability].orEmpty().filter(::isEnabled)

    companion object {
        /** Without a file, Longbox works as it did before FEAT-45: Metron for everything, eBay for prices. */
        val DEFAULT_CAPABILITIES: Map<Capability, List<IntegrationId>> = mapOf(
            Capability.CATALOG to listOf(IntegrationId.METRON),
            Capability.STORY_ARCS to listOf(IntegrationId.METRON),
            Capability.ISSUE_SUMMARIES to listOf(IntegrationId.METRON),
            Capability.CHARACTERS to listOf(IntegrationId.METRON),
            Capability.MARKETPLACE to listOf(IntegrationId.EBAY),
        )

        /** `INTEGRATIONS_FILE`'s file, which must exist when set; without it, the defaults. */
        fun fromEnvironment(env: Map<String, String>): IntegrationsConfig {
            val path = env["INTEGRATIONS_FILE"]?.takeIf { it.isNotBlank() } ?: return IntegrationsConfig()
            val file = File(path)
            if (!file.isFile) throw IntegrationsConfigException("INTEGRATIONS_FILE points at $path, which doesn't exist")
            return parse(file.readText())
        }

        fun parse(yaml: String): IntegrationsConfig {
            val root = try {
                Yaml(SafeConstructor(LoaderOptions())).load<Any?>(yaml)
            } catch (e: YAMLException) {
                throw IntegrationsConfigException("integrations.yml isn't valid YAML: ${e.message?.lineSequence()?.firstOrNull()}")
            } ?: return IntegrationsConfig()
            val top = root.asMap("the file")
            top.keys.firstOrNull { it !in TOP_KEYS }?.let { throw IntegrationsConfigException("Unknown section \"$it\": expected providers or capabilities") }

            val providers = top["providers"]?.asMap("providers").orEmpty().map { (name, block) ->
                providerId(name) to providerSettings(name, block)
            }.toMap()

            val capabilities = DEFAULT_CAPABILITIES + top["capabilities"]?.asMap("capabilities").orEmpty().map { (key, value) ->
                val capability = Capability.entries.firstOrNull { it.key == key }
                    ?: throw IntegrationsConfigException("Unknown capability \"$key\": expected ${Capability.entries.joinToString { it.key }}")
                capability to providerList(key, value)
            }
            return IntegrationsConfig(providers, capabilities)
        }

        private val TOP_KEYS = setOf("providers", "capabilities")

        private fun providerId(name: String): IntegrationId = IntegrationId.parse(name)?.takeIf { it.value == name.trim() }
            ?: throw IntegrationsConfigException("\"$name\" isn't a provider name: use lowercase letters, digits and dashes")

        private fun providerSettings(
            name: String,
            block: Any?,
        ): ProviderSettings {
            val fields = block?.asMap("providers.$name").orEmpty()
            val enabled = when (val value = fields["enabled"]) {
                null -> true
                is Boolean -> value
                else -> throw IntegrationsConfigException("providers.$name.enabled must be true or false, not \"$value\"")
            }
            val limits = fields["limits"]?.let { limitList("providers.$name.limits", it) }
            val settings = (fields - "enabled" - "limits").mapValues { (key, value) ->
                if (value is Map<*, *> || value is List<*>) throw IntegrationsConfigException("providers.$name.$key must be a single value")
                value.toString()
            }
            return ProviderSettings(enabled, settings, limits)
        }

        /**
         * `limits:` a set of named limits, each `{ requests: 20, per: minute, warnAt: 80%, blockAt: 90% }`. `per` is
         * second, minute, hour or day, or a number of seconds; the thresholds are a share of `requests` or a count.
         */
        private fun limitList(
            where: String,
            block: Any,
        ): List<ApiLimit> {
            val limits = block.asMap(where).map { (key, value) ->
                val fields = value?.asMap("$where.$key").orEmpty()
                fields.keys.firstOrNull { it !in LIMIT_KEYS }?.let {
                    throw IntegrationsConfigException("$where.$key has an unknown setting \"$it\": expected ${LIMIT_KEYS.joinToString()}")
                }
                val requests = (fields["requests"] as? Int)?.takeIf { it > 0 }
                    ?: throw IntegrationsConfigException("$where.$key.requests must be a whole number above 0")
                val window = when (val per = fields["per"]) {
                    is Int -> per.toLong().takeIf { it > 0 }
                    is String -> ApiLimit.WINDOWS[per.trim().lowercase()]
                    else -> null
                } ?: throw IntegrationsConfigException("$where.$key.per must be second, minute, hour, day or a number of seconds")
                val perResource = when (val each = fields["perResource"]) {
                    null -> false
                    is Boolean -> each
                    else -> throw IntegrationsConfigException("$where.$key.perResource must be true or false, not \"$each\"")
                }
                val blockAt = threshold("$where.$key.blockAt", fields["blockAt"], requests) ?: (requests * DEFAULT_BLOCK_PERCENT / 100).coerceAtLeast(1)
                val warnAt = threshold("$where.$key.warnAt", fields["warnAt"], requests) ?: (requests * DEFAULT_WARN_PERCENT / 100).coerceIn(1, blockAt)
                try {
                    ApiLimit(key, requests, window, warnAt = warnAt, blockAt = blockAt, perResource = perResource)
                } catch (e: IllegalArgumentException) {
                    throw IntegrationsConfigException("$where.${e.message?.removePrefix("limits.")}")
                }
            }
            if (limits.isEmpty()) throw IntegrationsConfigException("$where needs at least one limit, or leave it out for Longbox's defaults")
            return limits
        }

        /** "90%" of [requests], rounded down, or a plain count; null when it's left out. */
        private fun threshold(
            where: String,
            value: Any?,
            requests: Int,
        ): Int? {
            if (value == null) return null
            val count = when (value) {
                is Int -> value

                is String -> value.trim().takeIf { it.endsWith("%") }?.removeSuffix("%")?.trim()?.toIntOrNull()?.takeIf { it in 1..100 }
                    ?.let { (requests * it / 100).coerceAtLeast(1) }

                else -> null
            }
            return count ?: throw IntegrationsConfigException("$where must be a share like 90% or a number of requests, not \"$value\"")
        }

        private val LIMIT_KEYS = listOf("requests", "per", "perResource", "warnAt", "blockAt")
        private const val DEFAULT_WARN_PERCENT = 75
        private const val DEFAULT_BLOCK_PERCENT = 90

        /** `[a, b]`, a block list, a single name, or nothing at all (the capability is off). */
        private fun providerList(
            key: String,
            value: Any?,
        ): List<IntegrationId> {
            val names = when (value) {
                null -> emptyList()
                is String -> listOf(value)
                is List<*> -> value.map { it as? String ?: throw IntegrationsConfigException("capabilities.$key lists \"$it\", which isn't a provider name") }
                else -> throw IntegrationsConfigException("capabilities.$key must be a list of providers, like [metron]")
            }
            val ids = names.map(::providerId)
            if (ids.size != ids.toSet().size) throw IntegrationsConfigException("capabilities.$key lists a provider twice")
            return ids
        }

        @Suppress("UNCHECKED_CAST")
        private fun Any.asMap(where: String): Map<String, Any?> {
            if (this !is Map<*, *> || keys.any { it !is String }) throw IntegrationsConfigException("$where must be a set of name: value pairs")
            return this as Map<String, Any?>
        }
    }
}
