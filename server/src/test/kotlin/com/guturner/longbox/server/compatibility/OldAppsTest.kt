package com.guturner.longbox.server.compatibility

import com.guturner.longbox.server.ABSOLUTE_BATMAN_1
import com.guturner.longbox.server.FakeEbay
import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.libraryOnceLookedUp
import com.guturner.longbox.server.longboxServer
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An app that hasn't been updated yet, against the server as it is now. The server on the NAS updates itself; a phone
 * may be releases behind, and the DTOs the two share can't show what that breaks, since here both are always the same
 * version. So what each release's apps sent, and what they were answered, is kept in `src/test/resources/releases`, and
 * the server has to go on giving every one of them what they read: the same status, and every field, of the same type,
 * with the same names for things. Fields may be added; an app ignores what it doesn't know.
 *
 * Record a release when tagging it, and leave the files of older ones alone (see CONTRIBUTING.md):
 * `LONGBOX_RECORD_RELEASE=1.11.0 ./gradlew :server:test --tests '*OldAppsTest' --rerun`
 */
class OldAppsTest {

    private val releases = File("src/test/resources/releases")

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    @Test
    fun testRecordARelease() {
        // Given
        val release = System.getenv("LONGBOX_RECORD_RELEASE")
        Assume.assumeTrue("Not recording a release", release != null)

        // When
        val recorded = replay(CurrentApps.exchanges)

        // Then
        File(releases, "$release.json").writeText(json.encodeToString(ListSerializer(Exchange.serializer()), recorded) + "\n")
        assertTrue(recorded.all { it.status in 200..299 }, recorded.filterNot { it.status in 200..299 }.joinToString { "$it: ${it.status} ${it.answer}" })
    }

    @Test
    fun testEveryReleasesAppsStillGetWhatTheyRead() {
        // Given
        val recordings = releases.listFiles { file -> file.extension == "json" }.orEmpty().sorted()
        assertTrue(recordings.isNotEmpty(), "no releases in $releases")

        // When
        val broken = recordings.flatMap { file ->
            val then = json.decodeFromString(ListSerializer(Exchange.serializer()), file.readText())
            then.zip(replay(then)).flatMap { (old, new) -> old.missingFrom(new).map { "${file.nameWithoutExtension}: $old: $it" } }
        }

        // Then
        assertEquals(emptyList(), broken, broken.joinToString("\n", prefix = "\n"))
    }

    @Test
    fun testWhatAnOldAppWouldMissIsNoticed() {
        // Given
        fun answered(answer: String) = Exchange("GET", "/", status = 200, answer = json.parseToJsonElement(answer))
        val then = answered("""{"id":"a","state":"IN_BOX","count":1,"title":null,"arcs":[{"name":"The Zoo"}]}""")

        // When / Then: anything may be added
        assertEquals(
            emptyList(),
            then.missingFrom(answered("""{"id":"b","state":"IN_BOX","count":2,"title":"T","arcs":[{"name":"Owls","color":"RED"}],"new":1}""")),
        )
        // …and nothing dropped, renamed or changed in kind
        assertEquals(listOf("id is gone"), then.missingFrom(answered("""{"state":"IN_BOX","count":1,"arcs":[{"name":"The Zoo"}]}""")))
        assertEquals(listOf("state was IN_BOX, now BOXED"), then.missingFrom(answered("""{"id":"a","state":"BOXED","count":1,"arcs":[{"name":"The Zoo"}]}""")))
        assertEquals(
            listOf("count was a number, now a string"),
            then.missingFrom(answered("""{"id":"a","state":"IN_BOX","count":"1","arcs":[{"name":"The Zoo"}]}""")),
        )
        assertEquals(listOf("arcs.0.name is gone"), then.missingFrom(answered("""{"id":"a","state":"IN_BOX","count":1,"arcs":[{"title":"The Zoo"}]}""")))
        assertEquals(listOf("arcs had 1, now 0"), then.missingFrom(answered("""{"id":"a","state":"IN_BOX","count":1,"arcs":[]}""")))
        assertEquals(listOf("answered 200, now 410"), then.missingFrom(then.copy(status = 410)))
    }

    /** Sends [exchanges] in order to a fresh server, and returns them with what it answers now. */
    private fun replay(exchanges: List<Exchange>): List<Exchange> {
        val answered = mutableListOf<Exchange>()
        longboxServer({ it.copy(ebay = EbayConfig("ebay-client", "ebay-secret", "EBAY_US", requestsPerDay = 5_000)) }) {
            metron.issues += FakeMetron.Issue(
                CurrentApps.COMIC_ID,
                ABSOLUTE_BATMAN_1,
                "Absolute Batman",
                "1",
                summary = "A Batman with nothing but his wits.",
                arcs = listOf(FakeMetron.Arc(CurrentApps.ARC_ID, "The Zoo", "Bruce Wayne, without the fortune.")),
                characters = listOf("Batman"),
            )
            ebay.listings += FakeEbay.Listing("Absolute Batman #1 NM 9.4", "4.99", seller = "mycomicshop")
            val lookups = CompletableDeferred<Unit>()
            metron.hold = lookups // so a scan is always answered before it's looked up
            val today = LocalDate.now()
            val kept = mutableMapOf("thisWeek" to today.minusDays(today.dayOfWeek.value % 7L).toString()) // Sunday, as the apps count weeks
            exchanges.forEach { exchange ->
                if (exchange.afterLookups) {
                    lookups.complete(Unit)
                    jsonClient(kept["access"]).libraryOnceLookedUp()
                    // Time stops here: a scan queued again stays pending, as it's due later than now, and the API
                    // Monitor's last minute can't pass before it's read.
                    outside.now = Instant.now()
                }
                answered += send(exchange, kept)
            }
        }
        return answered
    }

    private suspend fun ServerUnderTest.send(
        exchange: Exchange,
        kept: MutableMap<String, String>,
    ): Exchange {
        fun String.filledIn() = kept.entries.fold(this) { text, (name, value) -> text.replace("{$name}", value) }
        val response = client.request(exchange.path.filledIn()) {
            method = HttpMethod.parse(exchange.method)
            kept["access"]?.let { bearerAuth(it) }
            exchange.body?.let {
                contentType(ContentType.Application.Json)
                setBody(it.toString().filledIn())
            }
        }
        val answer = response.bodyAsText().takeIf { it.isNotEmpty() }?.let(json::parseToJsonElement)
        exchange.keeps.forEach { (name, where) -> answer?.at(where)?.let { kept[name] = it } }
        // The ids and tokens made up this time are written the way requests refer to them.
        val named = kept.entries.fold(answer?.toString()) { text, (name, value) -> text?.replace("\"$value\"", "\"{$name}\"") }
        return exchange.copy(status = response.status.value, answer = named?.let(json::parseToJsonElement))
    }

    private fun JsonElement.at(path: String): String? = path.split('.').fold(this as JsonElement?) { found, key ->
        if (found is JsonArray) found.getOrNull(key.toInt()) else (found as? JsonObject)?.get(key)
    }?.jsonPrimitive?.content

    /** What an app that got this answer would no longer find in [new]'s. */
    private fun Exchange.missingFrom(new: Exchange): List<String> = when {
        status != new.status -> listOf("answered $status, now ${new.status}")
        else -> missing(answer ?: JsonNull, new.answer ?: JsonNull, "")
    }

    private fun missing(
        old: JsonElement,
        new: JsonElement?,
        path: String,
    ): List<String> = when {
        old is JsonNull -> emptyList()

        // the app copes without it
        new == null || new is JsonNull -> listOf("$path is gone")

        kind(old) != kind(new) -> listOf("$path was ${kind(old)}, now ${kind(new)}")

        old is JsonObject -> old.flatMap { (name, value) -> missing(value, (new as JsonObject)[name], "$path.$name".trimStart('.')) }

        old is JsonArray && (new as JsonArray).size < old.size -> listOf("$path had ${old.size}, now ${new.size}")

        old is JsonArray -> old.zip(new as JsonArray).flatMapIndexed { i, (was, now) -> missing(was, now, "$path.$i") }

        NAME.matches(old.jsonPrimitive.content) && old != new -> listOf("$path was ${old.jsonPrimitive.content}, now ${new.jsonPrimitive.content}")

        else -> emptyList()
    }

    private fun kind(element: JsonElement): String = when {
        element is JsonObject -> "an object"
        element is JsonArray -> "a list"
        (element as JsonPrimitive).isString -> "a string"
        element.content == "true" || element.content == "false" -> "a boolean"
        else -> "a number"
    }

    private companion object {
        /** An enum's name, such as IN_BOX, which an app matches exactly. */
        val NAME = Regex("[A-Z]+(_[A-Z]+)*")
    }
}
