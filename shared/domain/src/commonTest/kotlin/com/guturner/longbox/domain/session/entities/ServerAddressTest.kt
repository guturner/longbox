package com.guturner.longbox.domain.session.entities

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ServerAddressTest {
    private fun urlOf(typed: String) = assertIs<Result.Success<ServerAddress>>(ServerAddress.parse(typed), typed).value.url

    private fun refusalOf(typed: String) = assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(ServerAddress.parse(typed), typed).error).message

    @Test
    fun testAnAddressIsTakenHoweverItWasTypedOrPasted() {
        // Then
        for (typed in listOf(
            "nas.example.ts.net",
            " https://nas.example.ts.net/ ",
            "HTTPS://NAS.Example.ts.net",
            "https://nas.example.ts.net/containers?x=1",
        )) {
            assertEquals("https://nas.example.ts.net", urlOf(typed), typed)
        }
        assertEquals("https://longbox.example.com:8443", urlOf("longbox.example.com:8443"))
        assertEquals("https://192.168.1.20", urlOf("192.168.1.20"))
    }

    @Test
    fun testOnlyThisVeryMachineIsReachedWithoutEncryption() {
        // Then
        assertEquals("http://localhost:8080", urlOf("localhost:8080"))
        assertEquals("http://127.0.0.1:8080", urlOf("http://127.0.0.1:8080"))
        assertTrue("https://" in refusalOf("http://nas.example.ts.net"))
        assertTrue("https://" in refusalOf("http://localhost.evil.example"))
    }

    @Test
    fun testWhatIsNoAddressIsRefused() {
        // Then
        for (typed in listOf("", "   ", "my nas", "ftp://nas.example", "https://", "user@nas.example", "-nas.example", "nas.example:port")) {
            assertTrue("longbox.example.com" in refusalOf(typed), typed)
        }
    }

    @Test
    fun testTheHostIsJustTheName() {
        // Then
        assertEquals("nas.example.ts.net", assertIs<Result.Success<ServerAddress>>(ServerAddress.parse("https://NAS.example.ts.net:8443/x")).value.host)
    }
}
