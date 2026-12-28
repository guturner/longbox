package com.guturner.longbox.server

import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineSamples
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.CopyOnWriteArrayList

/** A stand-in for ComicVine, for tests that run the whole server: it knows one issue and one arc, from real answers of its. */
class FakeComicVine {
    val requests = CopyOnWriteArrayList<HttpRequestData>()

    fun httpClient() = HttpClient(
        MockEngine { request ->
            requests += request
            val answer = when (request.url.encodedPath) {
                "/api/issue/4000-$ISSUE_ID/" -> ComicVineSamples.ISSUE
                "/api/story_arc/4045-$ARC_ID/" -> ComicVineSamples.STORY_ARC
                "/api/story_arcs/" -> ComicVineSamples.SEARCH
                else -> ComicVineSamples.NOT_FOUND
            }
            respond(answer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) { expectSuccess = false }

    companion object {
        /** DC K.O. #1. */
        const val ISSUE_ID = 1_137_136L

        /** "Justice League" DC K.O. */
        const val ARC_ID = 61_292L
    }
}
