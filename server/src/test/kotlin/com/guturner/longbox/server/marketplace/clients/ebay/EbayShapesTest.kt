package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.server.FakeEbay
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRateLimitsResponse
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbaySearchResponse
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayTokenResponse
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Two of the three sides of what eBay's answers look like, as `MetronShapesTest` has them for Metron. `ebay-shapes.json`
 * says which fields Longbox reads from each, and of what type; here it's checked against the DTOs that read them and
 * [FakeEbay], which stands in for eBay in the tests of the whole server. The third side is eBay itself, which
 * `scripts/ebay-drift.py` checks against the same file, with your own keys.
 *
 * eBay leaves out what a listing hasn't got rather than sending null, whole objects included, so here it's a field's
 * name that says so: `price?` may be missing.
 */
@OptIn(ExperimentalSerializationApi::class)
class EbayShapesTest {

    private val file = File("src/test/resources/ebay-shapes.json")

    private val read = mapOf(
        "token" to EbayTokenResponse.serializer().descriptor,
        "search" to EbaySearchResponse.serializer().descriptor,
        "rateLimits" to EbayRateLimitsResponse.serializer().descriptor,
    )

    /** "string", "number", an object of these, or a list of one. */
    private fun shapeOf(type: SerialDescriptor): JsonElement = when (type.kind) {
        StructureKind.LIST -> buildJsonArray { add(shapeOf(type.getElementDescriptor(0))) }

        StructureKind.CLASS -> buildJsonObject {
            for (i in 0 until type.elementsCount) {
                put(
                    type.getElementName(i) + if (type.isElementOptional(i)) "?" else "",
                    shapeOf(type.getElementDescriptor(i)),
                )
            }
        }

        else -> JsonPrimitive(if (type.kind == PrimitiveKind.STRING) "string" else "number")
    }

    @Test
    fun testTheShapesAreWhatLongboxReads() {
        // Given
        val shapes = JsonObject(read.mapValues { (_, type) -> shapeOf(type) })
        val pretty = Json { prettyPrint = true }

        // Then: after changing an eBay DTO, copy the new shapes here and run the drift script
        assertEquals(pretty.encodeToString(JsonElement.serializer(), shapes) + "\n", file.readText().replace("\r\n", "\n"))
    }

    @Test
    fun testTheStandInForEbayAnswersInThoseShapes() = runBlocking {
        // Given
        val shapes = Json.parseToJsonElement(file.readText()).jsonObject
        val ebay = FakeEbay()
        ebay.listings += FakeEbay.Listing("Batman #1", "9.99")
        val http = ebay.httpClient()
        suspend fun HttpResponse.json() = Json.parseToJsonElement(bodyAsText())

        // When
        val answers = mapOf(
            "token" to http.post("https://api.ebay.com/identity/v1/oauth2/token").json(),
            "search" to http.get("https://api.ebay.com/buy/browse/v1/item_summary/search?q=batman").json(),
            "rateLimits" to http.get("https://api.ebay.com/developer/analytics/v1_beta/rate_limit/?api_context=buy&api_name=browse").json(),
        )

        // Then: what it answers is so, and it sends nothing eBay wouldn't
        assertEquals(shapes.keys, answers.keys)
        assertEquals(emptyList(), answers.flatMap { (name, answer) -> mismatches(shapes.getValue(name), answer, name) })
    }

    private fun mismatches(
        shape: JsonElement,
        answer: JsonElement,
        path: String,
    ): List<String> = when (shape) {
        is JsonObject -> if (answer !is JsonObject) {
            listOf("$path isn't an object")
        } else {
            val unknown = answer.keys - shape.keys.map { it.removeSuffix("?") }.toSet()
            unknown.map { "$path.$it isn't a field Longbox reads" } + shape.flatMap { (key, field) ->
                val name = key.removeSuffix("?")
                when (val value = answer[name]) {
                    null, JsonNull -> if (key.endsWith("?") && value == null) emptyList() else listOf("$path.$name is missing")
                    else -> mismatches(field, value, "$path.$name")
                }
            }
        }

        is JsonArray -> (answer as? JsonArray)?.flatMap { mismatches(shape.single(), it, "$path[]") } ?: listOf("$path isn't a list")

        else -> {
            val type = shape.jsonPrimitive.content
            if (answer is JsonPrimitive && answer.isString == (type == "string")) emptyList() else listOf("$path isn't a $type")
        }
    }
}
