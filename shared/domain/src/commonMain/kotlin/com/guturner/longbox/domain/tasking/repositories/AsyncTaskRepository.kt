package com.guturner.longbox.domain.tasking.repositories

import com.guturner.longbox.domain.tasking.entities.AsyncTask
import kotlinx.coroutines.flow.Flow

/** Where unfinished tasks come from (FEAT-52). Whatever does work in the background implements this for its own. */
interface AsyncTaskRepository {
    fun observeTasks(): Flow<List<AsyncTask>>
}
