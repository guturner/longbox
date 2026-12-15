package com.guturner.longbox.server.common

import com.guturner.longbox.domain.common.IntegrationId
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

/** One provider's block in `integrations.yml`: whether it's on, and any settings of its own. */
data class ProviderSettings(
    val enabled: Boolean = true,
    val settings: Map<String, String> = emptyMap(),
) {
    fun int(name: String): Int? = settings[name]?.let { it.toIntOrNull() ?: throw IntegrationsConfigException("$name must be a whole number, not \"$it\"") }
}

class IntegrationsConfigException(message: String) : IllegalArgumentException(message)

/**
 * Which integrations are on and which one does each job (FEAT-45), from `integrations.yml`:
 * ```yaml
 * providers:
 *   comicvine: { enabled: true }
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
            val settings = (fields - "enabled").mapValues { (key, value) ->
                if (value is Map<*, *> || value is List<*>) throw IntegrationsConfigException("providers.$name.$key must be a single value")
                value.toString()
            }
            return ProviderSettings(enabled, settings)
        }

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
