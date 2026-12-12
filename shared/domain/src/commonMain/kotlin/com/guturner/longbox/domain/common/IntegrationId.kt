package com.guturner.longbox.domain.common

import kotlin.jvm.JvmInline

/**
 * Names an outside service Longbox talks to, such as a catalog or marketplace (FEAT-45). The value is the name
 * `integrations.yml` uses, and what story arc ids carry as their source.
 */
@JvmInline
value class IntegrationId(val value: String) {
    /** How the apps show the source, e.g. "ComicVine arc". */
    val displayName: String get() = DISPLAY_NAMES[value] ?: value.replaceFirstChar { it.uppercase() }

    override fun toString() = value

    companion object {
        val METRON = IntegrationId("metron")
        val COMICVINE = IntegrationId("comicvine")
        val EBAY = IntegrationId("ebay")

        private val DISPLAY_NAMES = mapOf("metron" to "Metron", "comicvine" to "ComicVine", "ebay" to "eBay")

        /** Null for a name that isn't one: lowercase letters, digits and dashes, starting with a letter. */
        fun parse(value: String?): IntegrationId? = value?.trim()?.lowercase()?.takeIf { NAME.matches(it) }?.let(::IntegrationId)

        private val NAME = Regex("[a-z][a-z0-9-]{0,31}")
    }
}
