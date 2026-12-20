package com.guturner.longbox.presentation.settings.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.settings.entities.DisplaySettings
import com.guturner.longbox.domain.settings.repositories.DisplaySettingsRepository
import com.guturner.longbox.domain.settings.usecases.ChangeDisplaySettingsUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** This device's cover size, light or dark, and shelf zoom: each the name of the app's choice, or null for its default. */
class DisplaySettingsViewModel(
    displaySettingsRepository: DisplaySettingsRepository,
    private val changeDisplaySettingsUseCase: ChangeDisplaySettingsUseCase = ChangeDisplaySettingsUseCase(displaySettingsRepository),
) : ViewModel() {

    val state: StateFlow<DisplaySettings> = displaySettingsRepository.observeDisplaySettings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, DisplaySettings())

    fun setCoverSize(name: String) = change { it.copy(coverSize = name) }

    fun setThemeMode(name: String) = change { it.copy(themeMode = name) }

    fun setShelfZoom(name: String) = change { it.copy(shelfZoom = name) }

    private fun change(change: (DisplaySettings) -> DisplaySettings) {
        viewModelScope.launch { changeDisplaySettingsUseCase(change) }
    }
}
