package com.guturner.longbox.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** A shell that provides only what it must (the web app) gets the plainest version of everything else. */
class PlatformServicesDefaultsTest {
    private val bare = object : PlatformServices {
        override suspend fun requestGoogleIdToken(): String? = null
        override val scanner: ScannerContent? = null
    }

    @Test
    fun testABareShellHasNoQrCodesSettingsOrWindowControls() {
        assertFalse(bare.supportsQrCode)
        assertNull(bare.generateQrCode("https://longbox.example/b/1", 256))
        assertNull(bare.qrLabelOutput)
        assertFalse(bare.isCompactLayout)
        assertNull(bare.onOpenSettings)
        assertNull(bare.fileSaver)
        assertEquals("Unknown", bare.environment.platform)
        assertNull(bare.windowControls)
    }

    @Test
    fun testABareShellLoadsCoversFromWhereMetronKeepsThem() {
        assertEquals("https://static.metron.cloud/cover.jpg", bare.imageUrl("https://static.metron.cloud/cover.jpg"))
    }
}
