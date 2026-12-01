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
    val slotMap: List<ContainerId?> = emptyList(),
    val containersById: Map<ContainerId, Container> = emptyMap(),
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
        combine(containers.observeContainers(), containers.observeSlotMap(), transient, observeEntries) { list, rawSlotMap, t, entries ->
            val counts: Map<ContainerId?, Int> = entries.groupingBy { it.containerId }.eachCount()
            val updatedList = list
                .sortedWith(compareBy({ it.sortOrder }, { it.createdAtEpochMillis }))
                .map { container -> container.copy(entryCount = counts[container.id] ?: 0) }
            val known = updatedList.map { it.id.value }.toSet()
            val domainSlotMap = rawSlotMap.map { id -> id?.takeIf { it in known }?.let { ContainerId(it) } }
            val inMap = domainSlotMap.filterNotNull().toSet()
            val missing = updatedList.map { it.id }.filter { it !in inMap }
            val finalSlotMap = domainSlotMap + missing.map { it as ContainerId? }
            val containersById = updatedList.associateBy { it.id }
            ContainersState(
                containers = updatedList,
                slotMap = finalSlotMap,
                containersById = containersById,
                isLoading = t.isLoading,
                message = t.message,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContainersState(isLoading = true))

    fun refresh() {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            containers.refresh()
            transient.update { it.copy(isLoading = false) }
        }
    }

    init { refresh() }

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

    fun moveContainerToSlot(id: ContainerId, targetSlot: Int) {
        val current = state.value.slotMap
        val sourceSlot = current.indexOfFirst { it == id }
        if (sourceSlot < 0 || sourceSlot == targetSlot) return
        val mutable = current.toMutableList()
        while (mutable.size <= targetSlot) mutable.add(null)
        val displaced = mutable[targetSlot]
        mutable[targetSlot] = id
        if (sourceSlot < mutable.size) mutable[sourceSlot] = displaced
        viewModelScope.launch { containers.updateSlotMap(mutable.map { it?.value }) }
    }

    fun updateLabel(id: ContainerId, label: ContainerLabel?) {
        viewModelScope.launch {
            val result = containers.updateLabel(id, label)
            if (result is Outcome.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }
}
