package com.guturner.longbox.contract.tagging.dtos

import kotlinx.serialization.Serializable

/** An arc on the user's list (FEAT-33). [color] is a UserStoryArcColor name; [catalogId] is a saved catalog arc's id, in [catalogSource]. */
@Serializable
data class UserStoryArcDto(
    val id: String,
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val color: String? = null,
    val catalogId: Long? = null,
    /** Which catalog [catalogId] is in (FEAT-45); missing means Metron. */
    val catalogSource: String? = null,
    /** The user's own name for the arc (FEAT-46); missing for none. */
    val alias: String? = null,
)

/** An arc on the user's list as attached to a comic. */
@Serializable
data class UserStoryArcRefDto(
    val id: String,
    val name: String,
    val color: String? = null,
    val catalogId: Long? = null,
    /** Which catalog [catalogId] is in (FEAT-45); missing means Metron. */
    val catalogSource: String? = null,
)

/** `GET /api/v1/story-arcs`: the account's list, by name. */
@Serializable
data class UserStoryArcListResponse(val arcs: List<UserStoryArcDto>)

/** `POST /api/v1/story-arcs` adds an arc; `PUT /api/v1/story-arcs/{id}` saves changes to one. */
@Serializable
data class SaveUserStoryArcRequest(
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val color: String? = null,
    val catalogId: Long? = null,
    /** Which catalog [catalogId] is in (FEAT-45); missing means Metron. */
    val catalogSource: String? = null,
    /** The user's own name for the arc (FEAT-46); missing for none. */
    val alias: String? = null,
)

/** `POST /api/v1/story-arcs/{id}/entries`: attaches the arc to these comics. */
@Serializable
data class AttachUserStoryArcRequest(val entryIds: List<String>)
