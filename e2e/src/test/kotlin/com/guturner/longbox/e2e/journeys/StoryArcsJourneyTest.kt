package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The list of story arcs (FEAT-46): sorted, edited and removed, the same on every device. */
@OptIn(ExperimentalTestApi::class)
class StoryArcsJourneyTest {
    private fun Seeded.arcs() = runBlocking {
        phone.userStoryArcRepository.refreshArcs()
        phone.userStoryArcRepository.observeArcs().first()
    }

    /** The order as another device of the account sees it, once it has asked the server. */
    private fun Seeded.sort() = runBlocking {
        phone.userStoryArcRepository.refreshArcs()
        phone.userStoryArcRepository.observeSort().first()
    }

    /** Two arcs of the user's own, one with an alias. */
    private fun Longbox.seedArcs(): Seeded {
        val account = seed()
        runBlocking {
            assertIs<Result.Success<*>>(account.phone.userStoryArcRepository.createArc(UserStoryArcDraft("Night of the Owls", alias = "Zero Year")))
            assertIs<Result.Success<*>>(account.phone.userStoryArcRepository.createArc(UserStoryArcDraft("City of Owls", description = "Gotham's other half")))
        }
        return account
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openStoryArcs() {
        signIn()
        clickDescribed("Menu")
        click("Show All Comics")
        clickDescribed("Menu")
        click("Story Arcs")
        waitForText("Story arcs")
    }

    @Test
    fun testTheArcsAreSortedByNameDescendingAndBack() = Longbox.serve {
        val account = seedArcs()
        app {
            // Given
            openStoryArcs()
            waitForText("Night of the Owls")

            // When: sorted by name, Z to A, away from the boxes' order by alias
            clickDescribed("Sort")
            waitForText("Arcs without an alias go by their name.")
            click("Alias")
            clickTopmost("Name")
            waitForNoText("Arcs without an alias go by their name.")
            click("↑ Asc")
            click("Apply")

            // Then: kept for the account
            eventuallyNow<Any> {
                account.sort()
                    .takeIf { it.field == UserStoryArcSortField.NAME && !it.ascending }
            }

            // When: put back, after a look that's called off
            clickDescribed("Sort")
            click("Cancel")
            clickDescribed("Sort")
            click("Reset")

            // Then
            eventuallyNow<Any> {
                account.sort().takeIf { it.field == UserStoryArcSortField.ALIAS && it.ascending }
            }
        }
    }

    @Test
    fun testAnArcIsRenamedFromItsOptions() = Longbox.serve {
        val account = seedArcs()
        app {
            // Given
            openStoryArcs()

            // When
            clickDescribed("Options for City of Owls")
            click("Edit")
            val name = hasSetTextAction() and hasText("Name")
            waitForText("Edit arc")
            onAllNodes(name)[0].performTextClearance()
            onAllNodes(name)[0].performTextInput("City of Owls, Part 2")
            clickTopmost("Save")

            // Then
            eventuallyNow<Any> { account.arcs().takeIf { arcs -> arcs.any { it.name == "City of Owls, Part 2" } } }
        }
    }

    @Test
    fun testAnArcIsRemovedOnlyOnceTheUserIsSure() = Longbox.serve {
        val account = seedArcs()
        app {
            // Given
            openStoryArcs()

            // When: removal is asked for, then called off
            clickDescribed("Options for City of Owls")
            click("Remove")
            waitForText("Remove City of Owls?")
            click("Cancel")

            // Then: still there, with the two arcs the comics bring from Metron
            assertEquals(4, account.arcs().size)

            // When: asked for again, and confirmed
            clickDescribed("Options for City of Owls")
            click("Remove")
            clickTopmost("Remove")

            // Then
            eventuallyNow<Any> { account.arcs().takeIf { arcs -> arcs.size == 3 && arcs.none { it.name == "City of Owls" } } }
        }
    }

    @Test
    fun testWithNoArcsTheListSaysHowToAddOne() = Longbox.serve {
        seed(scans = emptyMap(), boxed = emptyMap(), boxes = emptyMap())
        app {
            openStoryArcs()
            waitForText("No arcs yet.", substring = true)
        }
    }

    @Test
    fun testAnArcFromTheCatalogIsFoundAndAddedWithAnAlias() = Longbox.serve {
        // Given: only Absolute Batman is collected, so the Court of Owls isn't one of the user's arcs yet
        val account = seed(
            scans = mapOf("Absolute Batman #1" to Longbox.ABSOLUTE_BATMAN_UPC + "00111"),
            boxed = emptyMap(),
        )
        app {
            openStoryArcs()
            clickDescribed("Add an arc")

            // When: the catalog is searched, and an arc picked
            typeInDialog("Owls")
            click("Court of Owls")

            // Then: what it is, before it's added
            waitForText("Badge colour")

            // When: given an alias and a colour, and added
            onAllNodes(hasSetTextAction() and hasText("Alias (optional)", substring = true))[0].performTextInput("Owls")
            clickDescribed("blue")
            clickTopmost("Add")

            // Then
            eventuallyNow<Any> { account.arcs().takeIf { arcs -> arcs.any { it.name == "Court of Owls" && it.alias == "Owls" } } }
        }
    }

    @Test
    fun testACatalogSearchWithNoMatchSaysSo() = Longbox.serve {
        seed()
        app {
            openStoryArcs()
            clickDescribed("Add an arc")
            typeInDialog("Xyzzy")
            waitForText("No arcs match.")
            click("Cancel")
        }
    }
}
