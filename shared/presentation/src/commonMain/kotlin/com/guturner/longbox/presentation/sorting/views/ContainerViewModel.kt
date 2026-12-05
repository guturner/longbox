package com.guturner.longbox.presentation.sorting.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.sorting.states.ContainerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ContainerViewModel(
    private val containersRepository: ContainerRepository,
    observeComicBookCollectionEntries: Flow<List<ComicBookCollectionEntry>>,
) : ViewModel() {

    private val transient = MutableStateFlow(Transient(isLoading = true))
    private data class Transient(
        val isLoading: Boolean = false,
        val message: UiMessage? = null,
    )

    val state: StateFlow<ContainerState> =
        combine(
            containersRepository.observeContainers(),
            containersRepository.observeContainerSlotMap(),
            transient,
            observeComicBookCollectionEntries,
        ) { list, rawSlotMap, t, entries ->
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

            ContainerState(
                containers = updatedList,
                slotMap = finalSlotMap,
                containersById = containersById,
                isLoading = t.isLoading,
                message = t.message,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContainerState(isLoading = true))

    fun refresh() {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            containersRepository.refreshContainers()
            transient.update { it.copy(isLoading = false) }
        }
    }

    init {
        refresh()
    }

    fun createContainer(
        name: String,
        kind: ContainerKind,
    ) {
        viewModelScope.launch {
            transient.update { it.copy(isLoading = true) }
            val result = containersRepository.createContainer(name, kind)
            transient.update { it.copy(isLoading = false, message = (result as? Result.Failure)?.error?.toUiMessage()) }
        }
    }

    fun renameContainer(
        id: ContainerId,
        newName: String,
    ) {
        viewModelScope.launch {
            val result = containersRepository.renameContainer(id, newName)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun deleteContainer(id: ContainerId) {
        viewModelScope.launch {
            val result = containersRepository.deleteContainer(id)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun moveContainerToSlot(
        id: ContainerId,
        targetSlot: Int,
    ) {
        val current = state.value.slotMap
        val sourceSlot = current.indexOfFirst { it == id }
        if (sourceSlot < 0 || sourceSlot == targetSlot) return
        val mutable = current.toMutableList()
        while (mutable.size <= targetSlot) mutable.add(null)
        val displaced = mutable[targetSlot]
        mutable[targetSlot] = id
        if (sourceSlot < mutable.size) mutable[sourceSlot] = displaced
        viewModelScope.launch { containersRepository.updateContainerSlotMap(mutable.map { it?.value }) }
    }

    fun updateLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ) {
        viewModelScope.launch {
            val result = containersRepository.updateContainerLabel(id, label)
            if (result is Result.Failure) transient.update { it.copy(message = result.error.toUiMessage()) }
        }
    }

    fun dismissMessage() = transient.update { it.copy(message = null) }
}
