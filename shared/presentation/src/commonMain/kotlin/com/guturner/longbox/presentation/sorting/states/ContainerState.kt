package com.guturner.longbox.presentation.sorting.states

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.SearchResult
import com.guturner.longbox.domain.sorting.entities.SearchSuggestion
import com.guturner.longbox.presentation.common.UiMessage

data class ContainerState(
    val containers: List<Container> = emptyList(),
    val slotMap: List<ContainerId?> = emptyList(),
    val containersById: Map<ContainerId, Container> = emptyMap(),
    /** Containers whose comics are still syncing, to or from this device (FIX-102). */
    val syncingContainerIds: Set<ContainerId> = emptySet(),
    val isLoading: Boolean = false,
    val message: UiMessage? = null,
    /** The collection-wide search above the shelves (FEAT-35). */
    val search: SearchState = SearchState(),
) {
    val stacks: List<Container> get() = containers.filter { it.kind == ContainerKind.STACK }
    val shortBoxes: List<Container> get() = containers.filter { it.kind == ContainerKind.SHORT_BOX }
    val longBoxes: List<Container> get() = containers.filter { it.kind == ContainerKind.LONG_BOX }
}

/** The shelves' search bar: what's typed, completions for it, and where its matches are (FEAT-35). */
data class SearchState(
    val text: String = "",
    val suggestions: List<SearchSuggestion> = emptyList(),
    /** Null when there's nothing (complete) to search for: every container shows as usual. */
    val result: SearchResult? = null,
    /** Why the query can't be used as typed, if it can't. */
    val problem: String? = null,
) {
    /** Whether [id] holds a match; every container does while nothing is being searched for. */
    fun highlights(id: ContainerId): Boolean = result == null || id in result.containerIds

    fun matchesIn(id: ContainerId): Int = result?.matchesByContainer?.get(id) ?: 0
}
