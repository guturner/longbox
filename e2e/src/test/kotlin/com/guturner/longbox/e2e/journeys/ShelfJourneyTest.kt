package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.e2e.Longbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shelf, the app's home: boxes made, renamed, labelled and taken away, and the way to everywhere else. */
@OptIn(ExperimentalTestApi::class)
class ShelfJourneyTest {
    /** The account's boxes, as the server has them. */
    private fun Seeded.boxesOnTheServer() = runBlocking {
        phone.containerRepository.refreshContainers()
        phone.containerRepository.observeContainers().first()
    }

    @Test
    fun testABoxIsMadeRenamedAndTakenAway() = Longbox.serve {
        val account = seed(scans = emptyMap(), boxes = emptyMap(), boxed = emptyMap())
        app {
            // Given: an empty shelf
            signIn()
            waitForText("No stacks or boxes yet.")

            // When: a box is made…
            clickDescribed("Add container")
            typeInDialog("Long Box 1")
            click("Long Box (up to 300 comics)")
            click("Create")

            // Then: it's on the shelf, and kept for the account
            waitForText("Long Box 1", substring = true)
            assertEquals(listOf("Long Box 1"), account.boxesOnTheServer().map { it.name })

            // When: it's renamed
            onAllNodesWithContentDescription("Options")[0].performClick()
            click("Rename")
            typeInDialog("1.2 - Death of the Family", clear = true)
            click("Rename")

            // Then
            waitForText("1.2 - Death of the Family", substring = true)
            assertEquals(listOf("1.2 - Death of the Family"), account.boxesOnTheServer().map { it.name })

            // When: it's taken away
            onAllNodesWithContentDescription("Options")[0].performClick()
            click("Remove")
            onAllNodes(androidx.compose.ui.test.hasText("Remove")).fetchSemanticsNodes().takeIf { it.isNotEmpty() }?.let { click("Remove") }

            // Then
            waitForText("No stacks or boxes yet.")
            assertEquals(emptyList(), account.boxesOnTheServer())
        }
    }

    @Test
    fun testABoxIsLabelledWithALogoAndText() = Longbox.serve {
        val account = seed(scans = emptyMap(), boxed = emptyMap())
        val platform = TestPlatform(googleToken(Longbox.OWNER))
        app(platform) {
            // Given
            signIn()
            waitForText("1.1 - Court of Owls", substring = true)

            // When: the box gets DC's logo with text under it, and its QR label is printed
            onAllNodesWithContentDescription("Options")[0].performClick()
            click("Label")
            waitForText("Select a logo above")
            clickDescribed(ContainerLabelLogo.DC.name)
            click("Logo + text below")
            typeInDialog("Bat-books")
            waitForDescription("QR code for 1.1 - Court of Owls")
            click("Print label")
            eventuallyNow { platform.printed.takeIf { it.isNotEmpty() } }
            click("Logo + text above")
            click("Save")

            // Then: kept for the account
            val label = eventuallyNow { account.boxesOnTheServer().first { it.name == "1.1 - Court of Owls" }.label }
            assertEquals(ContainerLabel(ContainerLabelLogo.DC, "Bat-books", ContainerLabelTextPosition.ABOVE, showInQr = true), label)
            assertEquals(listOf("longbox-label-1-1-court-of-owls.png"), platform.printed)

            // When: the label is cleared again
            onAllNodesWithContentDescription("Options")[0].performClick()
            click("Label")
            click("Include logo & text in QR label")
            click("Clear")

            // Then
            eventuallyNow { account.boxesOnTheServer().first { it.name == "1.1 - Court of Owls" }.takeIf { it.label == null } }
            Unit
        }
    }

    @Test
    fun testTheShelfIsSearchedByName() = Longbox.serve {
        seed()
        app {
            // Given
            signIn()
            waitForText("Long Box 1", substring = true)

            // When: a comic is looked for across every box
            onNodeWithText("Type to search").performTextInput("Batman")

            // Then: the box holding it is counted, and clearing the search puts the shelf back
            waitForDescription("matches", substring = true)
            clickDescribed("Clear search")
            waitForNoText("No comics match")
        }
    }

    @Test
    fun testTheMenuLeadsEverywhere() = Longbox.serve {
        seed(scans = emptyMap(), boxes = emptyMap(), boxed = emptyMap())
        val platform = TestPlatform(googleToken(Longbox.OWNER))
        app(platform) {
            signIn()
            for ((item, arrivesAt) in listOf(
                "Show All Comics" to "Longbox ·",
                "New Releases" to "New Releases",
                "Pull List" to "Pull List",
                "Story Arcs" to "Story arcs",
                "Tasks" to "Finished",
            )) {
                // When
                clickDescribed("Menu")
                click(item)

                // Then: there, and Home comes back to the shelf
                waitForText(arrivesAt, substring = true)
                clickDescribed("Home")
                waitForDescription("Add container")
            }

            // When: the debug tools are opened from Settings
            clickDescribed("Settings")
            click("Debug Tools")
            click("API Monitor")

            // Then: a page of its own
            waitForText("Limits now")
            clickDescribed("Home")

            // When: a request the app made is looked up in its log
            clickDescribed("Settings")
            click("Debug Tools")
            click("Logs")
            waitForText("Type to search").performTextInput("GET /api/v1/api-usage")
            click(" → 200", substring = true)

            // Then
            waitForText("Copy curl")
            waitForText("Copy response body")
        }
    }

    @Test
    fun testTheMenuAndTheCogAreOnEveryPageAndBackReturnsToIt() = Longbox.serve {
        seed()
        app {
            // Given: inside a box
            signIn()
            click("Long Box 1", substring = true)
            waitForDescription("Manual UPC Lookup")

            // When: the pull list is opened from there, and picked again while it shows
            clickDescribed("Menu")
            click("Pull List")
            waitForDescription("Edit pull list")
            clickDescribed("Menu")
            clickTopmost("Pull List")

            // Then: Settings opens there, and one Back is enough to be in the box again
            clickDescribed("Settings")
            waitForText("Cover Size")
            click("Close")
            clickDescribed("Back")
            waitForDescription("Manual UPC Lookup")
            waitForText("Long Box 1")

            // When: every comic is shown from inside the box
            clickDescribed("Menu")
            click("Show All Comics")

            // Then: the whole library, where Manual UPC Lookup has no box to add to
            waitForText("Longbox · 3")
            waitForNoDescription("Manual UPC Lookup")
        }
    }

    @Test
    fun testSigningOutReturnsToSignIn() = Longbox.serve {
        app {
            signIn()
            clickDescribed("Menu")
            click("Sign Out")
            waitForText("Sign in with Google")
        }
    }
}
