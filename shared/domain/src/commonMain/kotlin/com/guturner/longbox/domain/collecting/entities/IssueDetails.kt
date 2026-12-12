package com.guturner.longbox.domain.collecting.entities

/**
 * What one provider knows about an issue beyond the catalog's own record (FEAT-45). A null field means the
 * provider has nothing for it, so the next provider in `integrations.yml` gets a turn; an empty [storyArcs] list
 * counts as nothing too.
 */
data class IssueDetails(
    val summary: String? = null,
    val storyArcs: List<StoryArcRef>? = null,
) {
    val hasSummary: Boolean get() = !summary.isNullOrBlank()
    val hasStoryArcs: Boolean get() = !storyArcs.isNullOrEmpty()

    companion object {
        val NONE = IssueDetails()
    }
}
