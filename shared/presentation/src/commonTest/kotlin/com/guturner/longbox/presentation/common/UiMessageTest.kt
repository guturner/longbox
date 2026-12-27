package com.guturner.longbox.presentation.common

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.common.toUiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UiMessageTest {

    private val longBox = Fixtures.container("box", kind = ContainerKind.LONG_BOX, name = "Long Box 1", entryCount = 296)

    @Test
    fun testFullBoxSaysHowManyItHolds() {
        // When
        val message = ContainerRoom.Full(longBox.copy(entryCount = 300), room = 0, incoming = 1).toUiMessage()

        // Then
        assertEquals("Long Box 1 is full (300 comics). Pick another container.", message.text)
        assertTrue(message.isError)
    }

    @Test
    fun testNearlyFullBoxSaysHowManyMoreFit() {
        // When
        val message = ContainerRoom.Full(longBox, room = 4, incoming = 7).toUiMessage()

        // Then
        assertEquals("Long Box 1 only has room for 4 more comics, not 7.", message.text)
    }

    @Test
    fun testABusyCatalogSaysWhenItWillTryAgainIfItKnows() {
        assertEquals("The comic catalog is busy; retrying in about 2 min.", ApplicationError.RateLimited(61).toUiMessage().text)
        assertEquals("The comic catalog is busy.", ApplicationError.RateLimited(null).toUiMessage().text)
    }
}
