package com.guturner.longbox.server.collecting.clients.comicvine.mappers

import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineIssue
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineRef
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineStoryArc

/** ComicVine answers as Longbox's own types (FEAT-45). */
object ComicVineMapper {
    /** An issue's summary is its description (the deck is usually empty), and its arcs are ComicVine's. */
    fun asIssueDetails(issue: ComicVineIssue) = IssueDetails(
        summary = ComicVineText.toPlainText(issue.description) ?: issue.deck?.trim()?.ifEmpty { null },
        storyArcs = issue.storyArcCredits.mapNotNull(::asStoryArcRef),
        characters = issue.characterCredits.mapNotNull(::asCharacterRef).distinctBy { it.id }.sortedBy { it.name.lowercase() },
    )

    /** An arc's deck is a one-line summary; its description is usually a reading order, so it comes second. */
    fun asStoryArc(arc: ComicVineStoryArc) = StoryArc(
        id = StoryArcId(arc.id, IntegrationId.COMICVINE),
        name = arc.name.trim(),
        description = arc.deck?.trim()?.ifEmpty { null } ?: ComicVineText.toPlainText(arc.description),
        imageUrl = arc.image?.superUrl ?: arc.image?.mediumUrl,
    )

    /** A credited character, or null for one with no name to show (FEAT-49). */
    fun asCharacterRef(ref: ComicVineRef): CharacterRef? =
        ref.name?.trim()?.ifEmpty { null }?.let { CharacterRef(CharacterId(ref.id, IntegrationId.COMICVINE), it) }

    fun asStoryArcRef(ref: ComicVineRef): StoryArcRef? =
        ref.name?.trim()?.ifEmpty { null }?.let { StoryArcRef(StoryArcId(ref.id, IntegrationId.COMICVINE), it) }
}
