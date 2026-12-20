package com.guturner.longbox.data.settings.repositories

import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.domain.settings.entities.DisplaySettings
import com.guturner.longbox.domain.settings.repositories.DisplaySettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * This device's [DisplaySettings] in its own storage, under the keys they've always had, so no one's settings reset.
 * They show the app's defaults until the stored ones are read at launch.
 */
class KeyValueStoreDisplaySettingsRepository(
    private val store: KeyValueStore,
    scope: CoroutineScope,
) : DisplaySettingsRepository {

    private val settings = MutableStateFlow(DisplaySettings())

    init {
        scope.launch {
            val stored = DisplaySettings(
                coverSize = store.read(LocalStoreKeys.COVER_SIZE),
                themeMode = store.read(LocalStoreKeys.THEME_MODE),
                shelfZoom = store.read(LocalStoreKeys.SHELF_ZOOM),
            )
            // A change made before the stored settings were read wins over them.
            settings.compareAndSet(DisplaySettings(), stored)
        }
    }

    override fun observeDisplaySettings(): Flow<DisplaySettings> = settings.asStateFlow()

    override suspend fun saveDisplaySettings(settings: DisplaySettings) {
        val before = this.settings.value
        this.settings.value = settings
        save(LocalStoreKeys.COVER_SIZE, before.coverSize, settings.coverSize)
        save(LocalStoreKeys.THEME_MODE, before.themeMode, settings.themeMode)
        save(LocalStoreKeys.SHELF_ZOOM, before.shelfZoom, settings.shelfZoom)
    }

    private suspend fun save(
        key: String,
        before: String?,
        after: String?,
    ) {
        when {
            after == before -> Unit
            after == null -> store.delete(key)
            else -> store.write(key, after)
        }
    }
}
