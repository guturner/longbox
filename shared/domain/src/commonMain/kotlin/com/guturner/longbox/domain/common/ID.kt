package com.guturner.longbox.domain.common

import kotlin.jvm.JvmInline

@JvmInline
value class ComicBookId(val value: Long)

@JvmInline
value class ComicBookCollectionEntryId(val value: String)

@JvmInline
value class ComicBookCreatorId(val value: Long)

@JvmInline
value class ComicBookSeriesId(val value: Long)

@JvmInline
value class ContainerId(val value: String)

/** A comic book divider in a box (FEAT-47). */
@JvmInline
value class ComicBookDividerId(val value: String)

@JvmInline
value class PublisherId(val value: Long)

/**
 * A story arc in one catalog: ids are only unique within their [source], so Metron's arc 2071 and ComicVine's
 * arc 2071 are different arcs (FEAT-45). Arcs saved before FEAT-45 are all Metron's.
 */
data class StoryArcId(
    val value: Long,
    val source: IntegrationId = IntegrationId.METRON,
) {
    /** [source]'s name, or null for Metron: how arcs travel in links and requests, so older data reads the same. */
    val sourceName: String? get() = source.takeIf { it != IntegrationId.METRON }?.value

    companion object {
        /** A missing or unreadable [sourceName] means Metron, which is what every arc was before FEAT-45. */
        fun of(
            value: Long,
            sourceName: String?,
        ) = StoryArcId(value, IntegrationId.parse(sourceName) ?: IntegrationId.METRON)
    }
}

/** A task on the Tasks screen (FEAT-52): the same for as long as the work it stands for, across restarts if that's kept. */
@JvmInline
value class AsyncTaskId(val value: String)

@JvmInline
value class UserStoryArcId(val value: String)

/**
 * A character in one catalog (FEAT-49): like a [StoryArcId], unique only within its [source], so Metron's Batman
 * and ComicVine's Batman are told apart and a filter never mixes up two same-named characters.
 */
data class CharacterId(
    val value: Long,
    val source: IntegrationId = IntegrationId.METRON,
) {
    /** [source]'s name, or null for Metron, as for [StoryArcId.sourceName]. */
    val sourceName: String? get() = source.takeIf { it != IntegrationId.METRON }?.value

    companion object {
        /** A missing or unreadable [sourceName] means Metron. */
        fun of(
            value: Long,
            sourceName: String?,
        ) = CharacterId(value, IntegrationId.parse(sourceName) ?: IntegrationId.METRON)
    }
}
