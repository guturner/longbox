package com.guturner.longbox.domain.settings.usecases

import com.guturner.longbox.domain.settings.entities.DisplaySettings
import com.guturner.longbox.domain.settings.repositories.DisplaySettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ChangeDisplaySettingsUseCaseTest {

    private val saved = mutableListOf<DisplaySettings>()
    private val settings = MutableStateFlow(DisplaySettings(coverSize = "LARGE", themeMode = "DARK"))
    private val repository = object : DisplaySettingsRepository {
        override fun observeDisplaySettings(): Flow<DisplaySettings> = settings

        override suspend fun saveDisplaySettings(settings: DisplaySettings) {
            saved += settings
            this@ChangeDisplaySettingsUseCaseTest.settings.value = settings
        }
    }

    @Test
    fun testOneSettingChangesAndTheOthersStay() = runTest {
        // When
        ChangeDisplaySettingsUseCase(repository).invoke { it.copy(shelfZoom = "COMPACT") }

        // Then
        assertEquals(listOf(DisplaySettings(coverSize = "LARGE", themeMode = "DARK", shelfZoom = "COMPACT")), saved)
    }

    @Test
    fun testNoChangeSavesNothing() = runTest {
        // When
        ChangeDisplaySettingsUseCase(repository).invoke { it.copy(themeMode = "DARK") }

        // Then
        assertEquals(emptyList(), saved)
    }
}
