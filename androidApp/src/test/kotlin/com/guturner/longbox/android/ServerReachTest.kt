package com.guturner.longbox.android

import java.io.IOException
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerReachTest {
    private fun isLocal(vararg addresses: String) = isOnLocalNetwork("longbox.example.com") { addresses.map(InetAddress::getByName) }

    @Test
    fun testAHomeServerIsOnTheLocalNetworkWhateverItsName() {
        // Then: the ranges Android 17 lists
        for (address in listOf("192.168.1.20", "10.0.0.5", "172.16.3.4", "169.254.1.1", "100.64.0.1", "100.124.85.31", "fd7a:115c:a1e0::1", "fe80::1")) {
            assertTrue(isLocal(address), address)
        }
        assertTrue(isLocal("93.184.216.34", "192.168.1.20"), "one of its addresses is enough")
        assertTrue(isOnLocalNetwork("nas.local") { error("mDNS names aren't looked up") })
    }

    @Test
    fun testAServerOnTheInternetNeedsNoPermission() {
        // Then
        for (address in listOf("93.184.216.34", "100.128.0.1", "100.63.255.255", "172.32.0.1", "2606:2800:220:1::1")) assertFalse(isLocal(address), address)
        assertFalse(isOnLocalNetwork("nas.example") { throw IOException("no such host") })
    }

    @Test
    fun testOnlyAPhoneAlreadySignedInKeepsTheServerFromBefore() {
        // Then
        assertNull(serverBeforeTheyWereChosen(isSignedIn = false))
        assertEquals("https", serverBeforeTheyWereChosen(isSignedIn = true)?.substringBefore("://"))
    }
}
