package com.guturner.longbox.domain.collecting.entities

/**
 * What one provider knows about an issue beyond the catalog's own record (FEAT-45). A null field means the
 * provider has nothing for it, so the next provider in `integrations.yml` gets a turn; an empty [storyArcs] list
 * counts as nothing too.
 */
data class IssueDetails(
    val summary: String? = null,
    val storyArcs: List<StoryArcRef>? = null,
    /**
     * Who appears in the issue (FEAT-49). Unlike the other fields, null here means the provider hasn't been asked
     * yet (it was looked up before FEAT-49), so a background refresh asks again; an empty list is a real "none".
     */
    val characters: List<CharacterRef>? = null,
) {
    val hasSummary: Boolean get() = !summary.isNullOrBlank()
    val hasStoryArcs: Boolean get() = !storyArcs.isNullOrEmpty()
    val hasCharacters: Boolean get() = !characters.isNullOrEmpty()

    companion object {
        val NONE = IssueDetails()
    }
}
