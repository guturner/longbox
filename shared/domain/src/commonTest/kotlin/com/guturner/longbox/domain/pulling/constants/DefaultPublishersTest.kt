package com.guturner.longbox.domain.pulling.constants

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DefaultPublishersTest {

    @Test
    fun testNewReleasesFetchEveryKnownPublisher() {
        // Given / When / Then
        assertEquals(
            setOf(
                "Ablaze Publishing",
                "Archie Comics",
                "Benitez Productions",
                "Boom! Studios",
                "Dark Horse Comics",
                "DC Comics",
                "Dynamite Entertainment",
                "IDW Publishing",
                "Image Comics",
                "Marvel",
                "Titan Comics",
            ),
            NEW_RELEASE_PUBLISHERS,
        )
    }

    @Test
    fun testNewReleaseDefaultsLeaveAblazeAndArchieUnchecked() {
        // Given / When / Then: fetched so their chips show, but not checked until the user taps them
        assertEquals(NEW_RELEASE_PUBLISHERS - setOf("Ablaze Publishing", "Archie Comics"), DEFAULT_NEW_RELEASE_PUBLISHERS)
    }

    @Test
    fun testPullListDefaultsStayTheOriginalFour() {
        // Given / When / Then: new publishers are browsable, not pulled, until the user adds them
        assertEquals(setOf("DC Comics", "Dynamite Entertainment", "Marvel", "Titan Comics"), DEFAULT_PULL_LIST_PUBLISHERS)
    }

    @Test
    fun testPullListDefaultsAreAlsoNewReleaseDefaults() {
        // Given / When / Then
        assertTrue(DEFAULT_NEW_RELEASE_PUBLISHERS.containsAll(DEFAULT_PULL_LIST_PUBLISHERS))
    }
}
