package com.guturner.longbox.server

import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.EntryEventPublisher
import com.guturner.longbox.server.sorting.events.ContainerEvent
import com.guturner.longbox.server.sorting.events.ContainerEventPublisher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Combined event bus for entry and container events. */
class AppEventBus :
    EntryEventPublisher,
    ContainerEventPublisher {
    private val _comicBookCollectionEntryEvents = MutableSharedFlow<ComicBookCollectionEntryEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val _containerEvents = MutableSharedFlow<ContainerEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val comicBookCollectionEntryEvents: SharedFlow<ComicBookCollectionEntryEvent> = _comicBookCollectionEntryEvents.asSharedFlow()
    val containerEvents: SharedFlow<ContainerEvent> = _containerEvents.asSharedFlow()

    override suspend fun publish(event: ComicBookCollectionEntryEvent) {
        _comicBookCollectionEntryEvents.emit(event)
    }
    override suspend fun publish(event: ContainerEvent) {
        _containerEvents.emit(event)
    }
}
