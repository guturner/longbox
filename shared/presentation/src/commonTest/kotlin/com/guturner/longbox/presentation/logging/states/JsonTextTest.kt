package com.guturner.longbox.presentation.logging.states

import kotlin.test.Test
import kotlin.test.assertEquals

class JsonTextTest {
    @Test
    fun testJsonIsLaidOutOverLines() {
        assertEquals(
            """
            {
              "title": "Batman: \"Zero, Year\" {1}",
              "ids": [
                1,
                2
              ],
              "none": {},
              "empty": []
            }
            """.trimIndent(),
            JsonText.pretty("""{"title":"Batman: \"Zero, Year\" {1}","ids":[1, 2],"none":{ },"empty":[]}"""),
        )
    }

    @Test
    fun testJsonCutShortGoesAsFarAsItGoes() {
        assertEquals("[\n  {\n    \"title\": \"Bat", JsonText.pretty("""[{"title":"Bat"""))
    }

    @Test
    fun testAnythingElseIsLeftAlone() {
        listOf("", "Bad Gateway", "<html>{}</html>").forEach { assertEquals(it, JsonText.pretty(it)) }
    }
}
