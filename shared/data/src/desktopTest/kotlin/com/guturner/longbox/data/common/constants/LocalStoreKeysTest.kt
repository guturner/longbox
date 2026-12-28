package com.guturner.longbox.data.common.constants

import kotlin.test.Test
import kotlin.test.assertEquals

class LocalStoreKeysTest {

    @Test
    fun testEveryKeyIsEitherTheDevicesOrTheServers() {
        // Given: a key added and in neither set would follow the device to someone else's server (FIX-103)
        val keys = LocalStoreKeys::class.java.fields.filter { it.type == String::class.java }.map { it.get(null) as String }

        // Then
        assertEquals(keys.sorted(), (LocalStoreKeys.OF_THE_DEVICE.toList() + LocalStoreKeys.OF_THE_SERVER).sorted())
    }
}
