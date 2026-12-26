package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** One comic, opened from its box: what Metron says about it, who made it, its arcs, and where it's kept. */
@OptIn(ExperimentalTestApi::class)
class ComicJourneyTest {
    private fun Seeded.library() = runBlocking {
        phone.collectionRepository.refreshComicBookCollection()
        phone.collectionRepository.observeComicBookCollectionEntries().first()
    }

    /** Signs in and opens Batman #1 from the box it's in. */
    private fun androidx.compose.ui.test.ComposeUiTest.openBatman() {
        signIn()
        click("1.1 - Court of Owls", substring = true)
        click("Batman (2024) #1", substring = true)
        waitForText("Your Collection")
    }

    @Test
    fun testTheComicTellsItsStoryAndLeadsToItsWriterAndArc() = Longbox.serve {
        seed()
        app {
            // Given
            openBatman()

            // When: its writer is opened
            click("Scott Snyder")

            // Then: the writer's page, with what Metron says of him and the books of his in the library
            waitForText("Scott Snyder")
            waitForText("Born", substring = true)
            click("My books they wrote", substring = true)
            waitForText("Absolute Batman (2024)")
            clickDescribed("Back")
            clickDescribed("Back")
            waitForText("Your Collection")

            // When: its story arc is opened
            click("Story Arcs (1)")
            click("Court of Owls")
            waitForText("Gotham's oldest secret.")
            click("Open arc")

            // Then: the event's page, and from there the issues of it in the library
            click("Show my issues in this event")
            waitForText("Batman (2024)")
            clickDescribed("Back")
            clickDescribed("Back")

            // When: the arc's issues are shown straight from the comic
            click("Show in library")

            // Then
            waitForText("Batman (2024)")
        }
    }

    @Test
    fun testTheComicIsMovedToAnotherBoxAndTakenOut() = Longbox.serve {
        val account = seed()
        app {
            // Given
            openBatman()

            // When: moved to the long box
            click("Move")
            click("Long Box 1", substring = true)

            // Then
            eventuallyNow<Any> {
                account.library().single { it.comicBook!!.series.name == "Batman" }.takeIf {
                    it.containerId ==
                        account.boxes.getValue("Long Box 1").id
                }
            }

            // When: taken out of every box
            click("Move")
            click("Remove from container")

            // Then: back in the stack
            eventuallyNow<Any> { account.library().single { it.comicBook!!.series.name == "Batman" }.takeIf { it.containerId == null } }
        }
    }

    @Test
    fun testTheComicIsMovedIntoANewBox() = Longbox.serve {
        val account = seed()
        app {
            // Given
            openBatman()

            // When: a new box is made for it from the move sheet
            click("Move")
            click("+ Create new container")
            typeInDialog("Owls overflow")
            click("Create")

            // Then
            eventuallyNow<Any> {
                val box = runBlocking {
                    account.phone.containerRepository.refreshContainers()
                    account.phone.containerRepository.observeContainers().first()
                }
                    .firstOrNull { it.name == "Owls overflow" } ?: return@eventuallyNow null
                account.library().single { it.comicBook!!.series.name == "Batman" }.takeIf { it.containerId == box.id }
            }
        }
    }

    @Test
    fun testTheComicIsRemovedFromTheLibrary() = Longbox.serve {
        val account = seed()
        app {
            // Given
            openBatman()

            // When
            click("Remove")
            onAllNodes(hasText("Remove")).fetchSemanticsNodes().takeIf { it.isNotEmpty() }?.let { click("Remove") }

            // Then
            eventuallyNow<Any> { account.library().takeIf { library -> library.none { it.comicBook!!.series.name == "Batman" } } }
        }
    }

    @Test
    fun testItsSeriesIsAddedToThePullList() = Longbox.serve {
        val account = seed()
        app {
            // Given
            openBatman()

            // When: the series is tracked
            onAllNodes(isToggleable())[0].revealed().performClick()

            // Then
            eventuallyNow<Any> {
                runBlocking {
                    account.phone.pullList.refreshPullList()
                    account.phone.pullList.observePullList().first()
                }
                    .takeIf { list -> list.any { it is PullListEntry.BySeries } }
            }
        }
    }

    @Test
    fun testAnArcOfTheUsersOwnIsMadeAndAttached() = Longbox.serve {
        val account = seed()
        app {
            // Given
            openBatman()

            // When: a new arc of the user's own is made from the comic
            clickDescribed("Edit arcs")
            click("+ New arc")
            clickDescribed("Add an arc")
            typeInDialog("Night of the Owls")
            click("Make your own arc called", substring = true)
            clickDescribed("violet")
            click("Add")

            // Then: it's kept for the account, on this comic
            val arcs = eventuallyNow {
                runBlocking {
                    account.phone.userStoryArcRepository.refreshArcs()
                    account.phone.userStoryArcRepository.observeArcs().first()
                }.takeIf { it.isNotEmpty() }
            }
            assertTrue("Night of the Owls" in arcs.map { it.name })
        }
    }

    @Test
    fun testTheComicIsGivenAnAlias() = Longbox.serve {
        seed()
        app {
            // Given
            openBatman()

            // When
            clickDescribed("Edit alias")
            typeInDialog("1.1a")
            click("Save")

            // Then
            waitForText("1.1a", substring = true)
        }
    }
}
