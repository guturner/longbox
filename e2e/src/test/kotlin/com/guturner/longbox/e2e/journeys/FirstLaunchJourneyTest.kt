package com.guturner.longbox.e2e.journeys

import androidx.compose.ui.test.ExperimentalTestApi
import com.guturner.longbox.e2e.Longbox
import kotlin.test.Test
import kotlin.test.assertEquals

/** Someone who's just installed Longbox, knowing nothing but their server's address (FIX-103). */
@OptIn(ExperimentalTestApi::class)
class FirstLaunchJourneyTest {

    @Test
    fun testAFreshInstallNeedsOnlyTheServersAddress() = Longbox.serve {
        // Given
        val phone = platformOf(Longbox.OWNER)
        val address = baseUrlForProbe.removePrefix("http://")

        freshlyInstalledApp(phone) {
            // When
            waitForText("Connect to your server")
            typeInDialog(address)
            click("Connect")

            // Then: on to signing in there, and then to the shelves
            waitForText(baseUrlForProbe)
            signIn()
            assertEquals(listOf("127.0.0.1"), phone.reached)

            // When: the server's own new address, here its other name for itself
            clickDescribed("Settings")
            click("Server")
            click("Change server")
            typeInDialog(address.replace("127.0.0.1", "localhost"), clear = true)
            click("Connect")

            // Then: the same server, so still signed in
            waitForNoText("Set Longbox Server")
            waitForNoText("Change server")
            waitForDescription("Add container")
            clickDescribed("Settings")
            click("Server")
            waitForText(baseUrlForProbe.replace("127.0.0.1", "localhost"))
        }
    }
}
