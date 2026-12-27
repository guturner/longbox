package com.guturner.longbox.presentation.logging.views

import androidx.lifecycle.ViewModel
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import kotlinx.coroutines.flow.StateFlow

/** One log entry (#155), held on to while its page is open though the log may drop it meanwhile. */
class LogEntryViewModel(
    id: Long,
    log: StateFlow<List<AppLoggerEntry>>,
) : ViewModel() {
    /** Null when the log had already dropped it, as after a restart. */
    val entry: AppLoggerEntry? = log.value.firstOrNull { it.id == id }
}
