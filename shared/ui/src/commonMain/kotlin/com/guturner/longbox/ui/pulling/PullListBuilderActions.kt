package com.guturner.longbox.ui.pulling

import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.presentation.pulling.states.PullListEntryKind
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel

/** What the builder dialog can ask for; [PullListBuilderViewModel] provides each one. */
internal class PullListBuilderActions(
    val onChooseKind: (PullListEntryKind) -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onSelectPublisher: (ComicBookPublisher) -> Unit = {},
    val onSelectSeries: (ComicBookSeriesSummary) -> Unit = {},
    val onFromIssueChange: (String) -> Unit = {},
    val onToIssueChange: (String) -> Unit = {},
    val onExclusionQueryChange: (String) -> Unit = {},
    val onToggleExclusion: (ComicBookSeriesSummary) -> Unit = {},
    val onBack: () -> Unit = {},
    val onSave: () -> Boolean = { false },
)

internal fun PullListBuilderViewModel.actions() = PullListBuilderActions(
    onChooseKind = this::chooseKind,
    onQueryChange = this::updateQuery,
    onSelectPublisher = this::selectPublisher,
    onSelectSeries = this::selectSeries,
    onFromIssueChange = this::updateFromIssue,
    onToIssueChange = this::updateToIssue,
    onExclusionQueryChange = this::updateExclusionQuery,
    onToggleExclusion = this::toggleExclusion,
    onBack = this::back,
    onSave = this::save,
)
