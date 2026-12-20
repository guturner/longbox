package com.guturner.longbox.domain.settings.usecases

import com.guturner.longbox.domain.settings.entities.DisplaySettings
import com.guturner.longbox.domain.settings.repositories.DisplaySettingsRepository
import kotlinx.coroutines.flow.first

/** Changes one of this device's display settings, keeping the others as they are. */
class ChangeDisplaySettingsUseCase(private val displaySettingsRepository: DisplaySettingsRepository) {
    suspend operator fun invoke(change: (DisplaySettings) -> DisplaySettings) {
        val current = displaySettingsRepository.observeDisplaySettings().first()
        val changed = change(current)
        if (changed != current) displaySettingsRepository.saveDisplaySettings(changed)
    }
}
