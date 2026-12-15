package com.guturner.longbox.server.collecting.clients.comicvine.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every ComicVine answer (FEAT-45). [statusCode] 1 is OK; others are errors that ComicVine may still send with
 * HTTP 200, so it's checked on every response. A bad key, for example, answers
 * `{"error":"Invalid API Key","status_code":100,"results":[]}`.
 */
@Serializable
data class ComicVineResponse<T>(
    val error: String = "",
    @SerialName("status_code") val statusCode: Int,
    val results: T? = null,
)

/** ComicVine's `status_code` values (https://comicvine.gamespot.com/api/documentation). */
object ComicVineStatus {
    const val OK = 1
    const val INVALID_API_KEY = 100
    const val OBJECT_NOT_FOUND = 101
    const val RATE_LIMITED = 107
}

/** `issue/4000-{id}/`, with the fields Longbox asks for. */
@Serializable
data class ComicVineIssue(
    val id: Long,
    val name: String? = null,
    @SerialName("issue_number") val issueNumber: String? = null,
    /** A short plain-text summary; often null for issues. */
    val deck: String? = null,
    /** HTML. */
    val description: String? = null,
    @SerialName("story_arc_credits") val storyArcCredits: List<ComicVineRef> = emptyList(),
    /** Who appears in the issue (FEAT-49). */
    @SerialName("character_credits") val characterCredits: List<ComicVineRef> = emptyList(),
    @SerialName("site_detail_url") val siteDetailUrl: String? = null,
)

/** `story_arc/4045-{id}/`, with the fields Longbox asks for. */
@Serializable
data class ComicVineStoryArc(
    val id: Long,
    val name: String,
    val deck: String? = null,
    /** HTML: for arcs, usually a reading order of links rather than prose. */
    val description: String? = null,
    val image: ComicVineImage? = null,
    @SerialName("site_detail_url") val siteDetailUrl: String? = null,
)

/** An issue's arc, or a search result: just enough to name and link it. */
@Serializable
data class ComicVineRef(
    val id: Long,
    val name: String? = null,
)

@Serializable
data class ComicVineImage(
    @SerialName("medium_url") val mediumUrl: String? = null,
    @SerialName("super_url") val superUrl: String? = null,
)
