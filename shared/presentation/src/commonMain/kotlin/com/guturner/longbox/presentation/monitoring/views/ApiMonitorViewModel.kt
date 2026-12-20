package com.guturner.longbox.presentation.monitoring.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The API Monitor (FEAT-40): the server's Metron, ComicVine and eBay usage against the limits in its configuration.
 * Filters (provider, limit, resource, outcomes) work on the report already fetched; only a new range fetches again.
 */
class ApiMonitorViewModel(private val repository: ApiUsageRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ApiMonitorState())
    val state: StateFlow<ApiMonitorState> = mutableState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    /** Fetches again for the same range, keeping the chart up meanwhile. */
    fun refresh() = load()

    fun setRange(range: ApiUsageRange) {
        if (range == mutableState.value.range && mutableState.value.report !is Loadable.Failed) return
        mutableState.update { it.copy(range = range, selectedBucket = null) }
        load()
    }

    fun selectProvider(provider: IntegrationId) = mutableState.update {
        if (it.provider == provider) it else it.copy(provider = provider, limitKey = null, resource = null, selectedBucket = null)
    }

    fun selectLimit(key: String) = mutableState.update { it.copy(limitKey = key) }

    /** Null for every resource. */
    fun selectResource(resource: String?) = mutableState.update { it.copy(resource = resource) }

    /** Shows or hides one outcome's part of the bars; at least one stays shown. */
    fun toggleOutcome(outcome: ApiRequestOutcome) = mutableState.update { current ->
        val next = if (outcome in current.outcomes) current.outcomes - outcome else current.outcomes + outcome
        if (next.isEmpty()) current else current.copy(outcomes = next)
    }

    /** The bar tapped or pointed at; null to clear it. */
    fun selectBucket(index: Int?) = mutableState.update { current ->
        current.copy(selectedBucket = index?.takeIf { i -> current.chart?.bars?.indices?.contains(i) == true })
    }

    private fun load() {
        loadJob?.cancel()
        val range = mutableState.value.range
        mutableState.update { current ->
            if (current.report is Loadable.Ready) current.copy(isRefreshing = true, refreshError = null) else current.copy(report = Loadable.Loading)
        }
        loadJob = viewModelScope.launch {
            val result = repository.findUsage(range)
            mutableState.update { current ->
                val failedOverOld = result is Result.Failure && current.report is Loadable.Ready && current.report.value.range == range
                current.copy(
                    // A failed refresh keeps the last chart for the same range; anything else shows what came back.
                    report = if (failedOverOld) current.report else result.toLoadable(),
                    isRefreshing = false,
                    refreshError = (result as? Result.Failure)?.takeIf { failedOverOld }?.error?.toUiMessage(),
                )
            }
        }
    }
}
