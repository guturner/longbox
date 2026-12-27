package com.guturner.longbox.domain.logging.entities

import com.guturner.longbox.domain.logging.constants.ApiCallAuth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LoggedApiCallTest {
    private val call = LoggedApiCall("id-1", "GET", "https://longbox.test/api/v1/containers", durationMillis = 12)

    @Test
    fun testAReadIsAPlainCurl() {
        assertEquals("curl -i \\\n  'https://longbox.test/api/v1/containers'", call.toCurl())
    }

    @Test
    fun testAChangeCarriesItsMethodHeadersSessionAndBody() {
        // Given: a body with the one character single quotes can't hold
        val change = call.copy(
            method = "POST",
            requestHeaders = mapOf("Content-Type" to "application/json"),
            requestBody = LoggedBody("""{"name":"Guy's box"}"""),
            auth = ApiCallAuth.BEARER,
        )

        // Then
        assertEquals(
            """
            curl -i -X POST \
              -H 'Content-Type: application/json' \
              -H "Authorization: Bearer ${'$'}LONGBOX_TOKEN" \
              --data-raw '{"name":"Guy'\''s box"}' \
              'https://longbox.test/api/v1/containers'
            """.trimIndent(),
            change.toCurl(),
        )
    }

    @Test
    fun testTheWebsSessionIsACookie() {
        assertTrue("-b \"\$LONGBOX_COOKIE\"" in call.copy(auth = ApiCallAuth.COOKIE).toCurl())
    }

    @Test
    fun testABodyCutShortIsLeftToFillIn() {
        // When
        val curl = call.copy(method = "PUT", requestBody = LoggedBody("[1,2", isTruncated = true)).toCurl()

        // Then
        assertTrue("request-body.json" in curl)
        assertTrue("[1,2" !in curl)
    }
}
