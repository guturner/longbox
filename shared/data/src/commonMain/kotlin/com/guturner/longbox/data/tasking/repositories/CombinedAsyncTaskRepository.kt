package com.guturner.longbox.data.tasking.repositories

import com.guturner.longbox.domain.tasking.entities.AsyncTask
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart

/**
 * Every task in the app (FEAT-52): those of each of [sources], in that order. Something new that works in the background
 * joins the Tasks screen by implementing [AsyncTaskRepository] and being listed here, in the composition root.
 */
class CombinedAsyncTaskRepository(private val sources: List<AsyncTaskRepository>) : AsyncTaskRepository {
    // Each starts empty, so one still reading what it kept on the device doesn't hold up the rest.
    override fun observeTasks(): Flow<List<AsyncTask>> =
        combine(sources.map { source -> source.observeTasks().onStart { emit(emptyList()) } }) { tasks -> tasks.toList().flatten() }
}
