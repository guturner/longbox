package com.guturner.longbox.presentation.settings.views

import com.guturner.longbox.domain.settings.entities.DisplaySettings
import com.guturner.longbox.domain.settings.repositories.DisplaySettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DisplaySettingsViewModelTest {

    private val settings = MutableStateFlow(DisplaySettings(themeMode = "DARK"))
    private val repository = object : DisplaySettingsRepository {
        override fun observeDisplaySettings(): Flow<DisplaySettings> = settings

        override suspend fun saveDisplaySettings(settings: DisplaySettings) {
            this@DisplaySettingsViewModelTest.settings.value = settings
        }
    }

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testTheStoredSettingsShow() {
        // Then
        assertEquals(DisplaySettings(themeMode = "DARK"), DisplaySettingsViewModel(repository).state.value)
    }

    @Test
    fun testEachSettingChangesOnItsOwn() {
        // Given
        val vm = DisplaySettingsViewModel(repository)

        // When
        vm.setCoverSize("LARGE")
        vm.setShelfZoom("COMPACT")
        vm.setThemeMode("LIGHT")

        // Then
        assertEquals(DisplaySettings(coverSize = "LARGE", themeMode = "LIGHT", shelfZoom = "COMPACT"), vm.state.value)
    }
}
