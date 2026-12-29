package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import com.guturner.longbox.domain.session.results.ServerConnectionResult
import com.guturner.longbox.testing.FakeServerConnectionRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectToServerUseCaseTest {
    private val servers = FakeServerConnectionRepository()
    private val connectTo = ConnectToServerUseCase(servers)

    private fun addressOf(url: String) = assertIs<Result.Success<ServerAddress>>(ServerAddress.parse(url)).value

    /** This device has been using the server at [url], and has a library from it. */
    private fun givenConnection(
        url: String,
        serverId: String?,
    ) {
        servers.connection.value = ServerConnection(addressOf(url), serverId)
    }

    @Test
    fun testAFreshInstallUsesTheServerItFinds() = runTest {
        // Given
        servers.reachable["https://nas.example.ts.net"] = "mine"

        // When
        val result = connectTo("nas.example.ts.net")

        // Then
        assertEquals(ServerConnectionResult.Connected, result)
        assertEquals(ServerConnection(addressOf("nas.example.ts.net"), "mine"), servers.connection.value)
    }

    @Test
    fun testNothingChangesWhenThereIsNoServerThereOrNoAddress() = runTest {
        // Then
        assertEquals(ServerConnectionResult.Failed(ApplicationError.Offline), connectTo("nowhere.example"))
        assertIs<ApplicationError.InvalidInput>(assertIs<ServerConnectionResult.Failed>(connectTo("my nas")).error)
        assertNull(servers.connection.value)
    }

    @Test
    fun testTheSameServerAtANewAddressKeepsTheLibrary() = runTest {
        // Given
        givenConnection("https://longbox.home.example", "mine")
        servers.reachable["https://nas.example.ts.net"] = "mine"

        // When
        val result = connectTo("nas.example.ts.net")

        // Then
        assertEquals(ServerConnectionResult.Connected, result)
        assertEquals("https://nas.example.ts.net", servers.connection.value?.address?.url)
        assertTrue(servers.hasLibrary)
    }

    @Test
    fun testADifferentServerIsOnlyMovedToOnceTheUserAgrees() = runTest {
        // Given
        givenConnection("https://longbox.home.example", "mine")
        servers.reachable["https://friend.example"] = "theirs"

        // When / Then
        assertEquals(ServerConnectionResult.DifferentServer, connectTo("friend.example"))
        assertEquals("mine", servers.connection.value?.serverId)
        assertTrue(servers.hasLibrary)

        // When / Then
        assertEquals(ServerConnectionResult.Connected, connectTo("friend.example", startOver = true))
        assertEquals("theirs", servers.connection.value?.serverId)
        assertFalse(servers.hasLibrary)
    }

    @Test
    fun testAnotherServerAtTheSameAddressIsStillADifferentOne() = runTest {
        // Given: the NAS was reinstalled with an empty database
        givenConnection("https://nas.example.ts.net", "before")
        servers.reachable["https://nas.example.ts.net"] = "after"

        // Then
        assertEquals(ServerConnectionResult.DifferentServer, connectTo("nas.example.ts.net"))
    }

    @Test
    fun testAServerInUseSinceBeforeIdsIsAskedForItsOwn() = runTest {
        // Given: a phone updated from before FIX-103
        givenConnection("https://longbox.home.example", serverId = null)
        servers.reachable["https://longbox.home.example"] = "mine"
        servers.reachable["https://nas.example.ts.net"] = "mine"
        servers.reachable["https://friend.example"] = "theirs"

        // Then
        assertEquals(ServerConnectionResult.DifferentServer, connectTo("friend.example"))
        assertEquals(ServerConnectionResult.Connected, connectTo("nas.example.ts.net"))
        assertTrue(servers.hasLibrary)
    }

    @Test
    fun testWhenItCannotBeToldTheUserIsAsked() = runTest {
        // Given: the old address no longer answers, so there's no saying whether this is the same server
        givenConnection("https://longbox.home.example", serverId = null)
        servers.reachable["https://nas.example.ts.net"] = "mine"

        // Then
        assertEquals(ServerConnectionResult.DifferentServer, connectTo("nas.example.ts.net"))

        // Then: the very same address needs no asking
        servers.reachable["https://longbox.home.example"] = "mine"
        assertEquals(ServerConnectionResult.Connected, connectTo("longbox.home.example"))
        assertEquals("mine", servers.connection.value?.serverId)
    }
}
