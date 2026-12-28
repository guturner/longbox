package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test

/** The shelves on the home screen (FEAT-12, FIX-73): boxes moved between slots, and the shelves zoomed and panned. */
@OptIn(ExperimentalTestApi::class)
class ShelfArrangingJourneyTest {
    private fun Seeded.slots() = runBlocking {
        phone.containerRepository.refreshContainers()
        phone.containerRepository.observeContainers().first().associate { it.name to it.sortOrder }
    }

    @Test
    fun testABoxIsDraggedIntoAnotherSlotForEveryDevice() = Longbox.serve {
        val account = seed()
        app {
            // Given: both boxes on the shelf
            signIn()
            waitForText("Long Box 1", substring = true)
            val before = account.slots()
            val from = onAllNodes(hasText("Long Box 1", substring = true))[0].fetchSemanticsNode().boundsInRoot.center
            val to = onAllNodes(hasText("1.1 - Court of Owls", substring = true))[0].fetchSemanticsNode().boundsInRoot.center

            // When: Long Box 1 is held, carried onto the other box's slot, and let go
            onAllNodes(isRoot())[0].performTouchInput {
                down(from)
                advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
                moveTo(from + Offset(4f, 4f))
                advanceEventTime(50)
                moveTo(to)
                advanceEventTime(50)
                up()
            }

            // Then: its slot has changed on the server
            eventuallyNow<Any> { account.slots().takeIf { it["Long Box 1"] != before["Long Box 1"] } }
        }
    }

    @Test
    fun testPinchingTheShelvesApartZoomsThemIn() = Longbox.serve {
        seed()
        app {
            // Given
            signIn()
            waitForText("Long Box 1", substring = true)
            fun gap(): Float {
                fun left(box: String) = onAllNodes(hasText(box, substring = true))[0].fetchSemanticsNode().boundsInRoot.left
                return abs(left("Long Box 1") - left("1.1 - Court of Owls"))
            }
            val before = gap()

            // When
            onAllNodes(isRoot())[0].performTouchInput {
                pinch(center - Offset(20f, 0f), center - Offset(250f, 0f), center + Offset(20f, 0f), center + Offset(250f, 0f))
            }

            // Then: the app takes the new zoom, so the boxes stand further apart
            waitUntil(timeoutMillis = 30_000) { gap() > before * 1.1f }
        }
    }
}
