package com.guturner.longbox.presentation.session.views

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import com.guturner.longbox.domain.session.usecases.ConnectToServerUseCase
import com.guturner.longbox.testing.FakeServerConnectionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ServerConnectionViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(main)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun connectionTo(url: String) = ServerConnection(assertIs<Result.Success<ServerAddress>>(ServerAddress.parse(url)).value, "mine")

    private val home = FakeServerConnectionRepository(
        connectionTo("https://home.example"),
        mutableMapOf("https://home.example" to "mine", "https://friend.example" to "theirs"),
    )

    private fun viewModel(
        servers: FakeServerConnectionRepository,
        address: String = "",
    ) = ServerConnectionViewModel(ConnectToServerUseCase(servers), address)

    @Test
    fun testConnectingIsDoneOnceTheServerAnswers() {
        // Given
        val servers = FakeServerConnectionRepository(reachable = mutableMapOf("https://nas.example" to "mine"))
        val vm = viewModel(servers)
        vm.setAddress("nas.example")

        // When / Then
        vm.connect()
        assertTrue(vm.state.value.isConnecting)
        vm.connect() // an impatient second press
        main.scheduler.runCurrent()
        assertFalse(vm.state.value.isConnecting)
        assertTrue(vm.state.value.isDone)
        assertEquals("https://nas.example", servers.connection.value?.address?.url)
    }

    @Test
    fun testAMistakeIsExplainedUntilTheAddressIsCorrected() {
        // Given
        val vm = viewModel(FakeServerConnectionRepository(), "nowhere.example")

        // When
        vm.connect()
        main.scheduler.runCurrent()

        // Then
        assertTrue("Nothing answered" in vm.state.value.message?.text.orEmpty())
        vm.setAddress("my nas")
        assertNull(vm.state.value.message)
        assertNull(vm.host)

        // When
        vm.connect()
        main.scheduler.runCurrent()

        // Then
        assertTrue("doesn't look like an address" in vm.state.value.message?.text.orEmpty())
        assertFalse(vm.state.value.isDone)
    }

    @Test
    fun testMovingToADifferentServerIsAskedAboutAndCanBeDeclined() {
        // Given
        val vm = viewModel(home, "https://home.example")
        vm.setAddress("friend.example")
        assertEquals("friend.example", vm.host)

        // When / Then
        vm.connect()
        main.scheduler.runCurrent()
        assertTrue(vm.state.value.asksToStartOver)
        vm.keepCurrentServer()
        assertFalse(vm.state.value.asksToStartOver)
        assertTrue(home.hasLibrary)

        // When / Then
        vm.connect()
        main.scheduler.runCurrent()
        vm.startOver()
        main.scheduler.runCurrent()
        assertTrue(vm.state.value.isDone)
        assertFalse(home.hasLibrary)
        assertEquals("theirs", home.connection.value?.serverId)
    }
}
