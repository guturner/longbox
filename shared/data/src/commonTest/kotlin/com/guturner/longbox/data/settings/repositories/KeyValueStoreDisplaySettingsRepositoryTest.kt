package com.guturner.longbox.data.settings.repositories

import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.domain.settings.entities.DisplaySettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyValueStoreDisplaySettingsRepositoryTest {

    private val store = InMemoryKeyValueStore()

    @Test
    fun testTheSettingsSavedBeforeAreReadAtLaunch() = runTest {
        // Given: saved under the keys the app has always used
        store.write(LocalStoreKeys.COVER_SIZE, "LARGE")
        store.write(LocalStoreKeys.THEME_MODE, "DARK")

        // When
        val repository = KeyValueStoreDisplaySettingsRepository(store, backgroundScope)
        testScheduler.runCurrent()

        // Then
        assertEquals(DisplaySettings(coverSize = "LARGE", themeMode = "DARK"), repository.observeDisplaySettings().first())
    }

    @Test
    fun testASavedChangeShowsAtOnceAndIsKept() = runTest {
        // Given
        store.write(LocalStoreKeys.SHELF_ZOOM, "DETAILED")
        val repository = KeyValueStoreDisplaySettingsRepository(store, backgroundScope)
        testScheduler.runCurrent()

        // When: a zoom chosen, and the shelf zoom put back to the default
        repository.saveDisplaySettings(DisplaySettings(coverSize = "SMALL"))

        // Then
        assertEquals(DisplaySettings(coverSize = "SMALL"), repository.observeDisplaySettings().first())
        assertEquals("SMALL", store.read(LocalStoreKeys.COVER_SIZE))
        assertNull(store.read(LocalStoreKeys.SHELF_ZOOM))
    }

    @Test
    fun testAChangeMadeBeforeTheStoredOnesAreReadWins() = runTest {
        // Given
        store.write(LocalStoreKeys.THEME_MODE, "DARK")
        val repository = KeyValueStoreDisplaySettingsRepository(store, backgroundScope)

        // When: saved before the read at launch has run
        repository.saveDisplaySettings(DisplaySettings(themeMode = "LIGHT"))
        testScheduler.runCurrent()

        // Then
        assertEquals(DisplaySettings(themeMode = "LIGHT"), repository.observeDisplaySettings().first())
    }
}
