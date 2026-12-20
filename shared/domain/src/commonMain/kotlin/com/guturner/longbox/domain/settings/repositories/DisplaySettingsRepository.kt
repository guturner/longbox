package com.guturner.longbox.domain.settings.repositories

import com.guturner.longbox.domain.settings.entities.DisplaySettings
import kotlinx.coroutines.flow.Flow

/** This device's [DisplaySettings]: shown at once when changed, and kept for the next launch. */
interface DisplaySettingsRepository {
    fun observeDisplaySettings(): Flow<DisplaySettings>

    suspend fun saveDisplaySettings(settings: DisplaySettings)
}
