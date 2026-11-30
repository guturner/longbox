package com.guturner.longbox.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.model.CollectionEntry
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.ContainerLabel
import com.guturner.longbox.domain.model.Outcome
import com.guturner.longbox.domain.repository.ContainerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContainersState(
    val containers: List<Container> = emptyList(),
    val shelfBreaks: Set<ContainerId> = emptySet(),
    val isLoading: Boolean = false,
    val message: UiMessage? = null,
) {
    val stacks: List<Container> get() = containers.filter { it.kind == ContainerKind.STACK }
    val shortBoxes: List<Container> get() = containers.filter { it.kind == ContainerKind.SHORT_BOX }
    val longBoxes: List<Container> get() = containers.filter { it.kind == ContainerKind.LONG_BOX }
}

class ContainersViewModel(
    private val containers: ContainerRepository,
    observeEntries: Flow<List<CollectionEntry>>,
) : ViewModel() {

    private val transient = MutableStateFlow(Transient(isLoading = true))
    private data class Transient(val isLoading: Boolean = false, val message: UiMessage? = null)

    val state: StateFlow<ContainersState> =
        combine(containers.observeContainers(), containers.observeShelfBreaks(), transient, observeEntries) { list, breaks, t, entries ->
            // Count entries per container from the merged (cache+outbox) collection so the badge
            // on the home screen always matches the count the user sees inside the container.
            val counts: Map<ContainerId?, Int> = entries.groupingBy { it.containerId }.eachCount()
            ContainersState(
                containers = list
                    .sortedWith(compareBy({ it.sortOrder }, { it.createdAtEpochMillis }))
                    .map { container -> container.copy(entryCount = counts[container.id] ?: 0) },
                shelfBreaks = breaks,
                isLoading = t.isLoading,
                message = t.message,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContainersState(isLoading = true))

    init {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            containers.refresh()
            transient.update { it.copy(isLoading = false) }
        }
    }

    fun createContainer(name: String, kind: ContainerKind) {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            val result = containers.createContainer(name, kind)
            transient.update { it.copy(isLoading = false, message = (result as? Outcome.Failure)?.error?.toUiMessage()) }
        }
    }

    fun renameContainer(id: ContainerId, newName: String) {
        viewModelScope.launch {
            val result = containers.renameContainer(id, newName)
            if (result is Outcome.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun deleteContainer(id: ContainerId) {
        viewModelScope.launch {
            val result = containers.deleteContainer(id)
            if (result is Outcome.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun moveContainerUp(id: ContainerId) {
        val current = transient.value
        val ordered = state.value.containers
        val idx = ordered.indexOfFirst { it.id == id }
        if (idx <= 0) return
        val reordered = ordered.toMutableList().also { list ->
            val tmp = list[idx]; list[idx] = list[idx - 1]; list[idx - 1] = tmp
        }
        viewModelScope.launch { containers.reorderContainers(reordered.map { it.id }) }
    }

    fun moveContainerDown(id: ContainerId) {
        val ordered = state.value.containers
        val idx = ordered.indexOfFirst { it.id == id }
        if (idx < 0 || idx >= ordered.lastIndex) return
        val reordered = ordered.toMutableList().also { list ->
            val tmp = list[idx]; list[idx] = list[idx + 1]; list[idx + 1] = tmp
        }
        viewModelScope.launch { containers.reorderContainers(reordered.map { it.id }) }
    }

    /** Moves container to [targetIndex] in the flat ordered list (0-based, clamped). */
    fun moveContainerToIndex(id: ContainerId, targetIndex: Int) {
        val ordered = state.value.containers
        val from = ordered.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = targetIndex.coerceIn(0, ordered.lastIndex)
        if (from == to) return
        val reordered = ordered.toMutableList().also { list ->
            val item = list.removeAt(from)
            list.add(to, item)
        }
        viewModelScope.launch { containers.reorderContainers(reordered.map { it.id }) }
    }

    /**
     * Moves container to end of the flat list and marks it as a shelf break so it always
     * starts a new shelf row, regardless of how many containers are on the previous shelf.
     */
    fun moveContainerToNewShelf(id: ContainerId) {
        val ordered = state.value.containers
        val from = ordered.indexOfFirst { it.id == id }
        if (from < 0) return
        val reordered = ordered.toMutableList().also { list ->
            val item = list.removeAt(from)
            list.add(item)
        }
        viewModelScope.launch {
            containers.reorderContainers(reordered.map { it.id })
            containers.addShelfBreak(id)
        }
    }

    fun updateLabel(id: ContainerId, label: ContainerLabel?) {
        viewModelScope.launch {
            val result = containers.updateLabel(id, label)
            if (result is Outcome.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }
}
