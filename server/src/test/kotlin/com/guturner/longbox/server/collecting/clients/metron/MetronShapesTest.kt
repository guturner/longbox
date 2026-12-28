package com.guturner.longbox.server.collecting.clients.metron

import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCreator
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronSeriesListItem
import io.ktor.client.request.get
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Two of the three sides of what Metron's answers look like. `metron-shapes.json` says which fields Longbox reads from
 * each, and of what type; here it's checked against the DTOs that read them and [FakeMetron], which stands in for
 * Metron in every other test. The third side is Metron itself, which `scripts/metron-drift.py` checks against the same
 * file, with your own account.
 */
@OptIn(ExperimentalSerializationApi::class)
class MetronShapesTest {

    private val file = File("src/test/resources/metron-shapes.json")

    private val read = mapOf(
        "issue" to MetronIssue.serializer().descriptor,
        "issueListItem" to MetronIssueListItem.serializer().descriptor,
        "seriesListItem" to MetronSeriesListItem.serializer().descriptor,
        "publisherListItem" to MetronGeneric.serializer().descriptor,
        "arcListItem" to MetronGeneric.serializer().descriptor,
        "arc" to MetronArc.serializer().descriptor,
        "creator" to MetronCreator.serializer().descriptor,
    )

    /** "string", "number?" (may be missing or null), an object of these, or a list of one. */
    private fun shapeOf(
        type: SerialDescriptor,
        isOptional: Boolean = false,
    ): JsonElement = when (type.kind) {
        StructureKind.LIST -> buildJsonArray { add(shapeOf(type.getElementDescriptor(0))) }

        StructureKind.CLASS -> buildJsonObject {
            for (i in 0 until type.elementsCount) put(type.getElementName(i), shapeOf(type.getElementDescriptor(i), type.isElementOptional(i)))
        }

        else -> JsonPrimitive((if (type.kind == PrimitiveKind.STRING) "string" else "number") + if (isOptional || type.isNullable) "?" else "")
    }

    @Test
    fun testTheShapesAreWhatLongboxReads() {
        // Given
        val shapes = JsonObject(read.mapValues { (_, type) -> shapeOf(type) })
        val pretty = Json { prettyPrint = true }

        // Then: after changing a Metron DTO, copy the new shapes here and run the drift script
        assertEquals(pretty.encodeToString(JsonElement.serializer(), shapes) + "\n", file.readText().replace("\r\n", "\n"))
    }

    @Test
    fun testTheStandInForMetronAnswersInThoseShapes() = runBlocking {
        // Given
        val shapes = Json.parseToJsonElement(file.readText()).jsonObject
        val metron = FakeMetron()
        metron.issues +=
            FakeMetron.Issue(
                7,
                "75960609558200111",
                "Absolute Batman",
                "1",
                arcs = listOf(FakeMetron.Arc(501, "The Zoo", cvId = 9)),
                characters = listOf("Batman"),
            )
        val http = metron.httpClient()
        suspend fun ask(path: String) = Json.parseToJsonElement(http.get("https://metron.cloud/api/$path").bodyAsText())
        suspend fun firstOf(path: String) = ask(path).jsonObject.getValue("results").jsonArray.first()

        // When
        val answers = mapOf(
            "issue" to ask("issue/7/"),
            "issueListItem" to firstOf("issue/?upc=75960609558200111"),
            "seriesListItem" to firstOf("series/?name=batman"),
            "publisherListItem" to firstOf("publisher/?name=dc"),
            "arcListItem" to firstOf("arc/?name=zoo"),
            "arc" to ask("arc/501/"),
            "creator" to ask("creator/${FakeMetron.WRITER_ID}/"),
        )

        // Then
        assertEquals(shapes.keys, answers.keys)
        assertEquals(emptyList(), answers.flatMap { (name, answer) -> mismatches(shapes.getValue(name), answer, name) })
    }

    private fun mismatches(
        shape: JsonElement,
        answer: JsonElement?,
        path: String,
    ): List<String> = when (shape) {
        is JsonObject ->
            if (answer !is JsonObject) listOf("$path isn't an object") else shape.flatMap { (name, field) -> mismatches(field, answer[name], "$path.$name") }

        is JsonArray -> (answer as? JsonArray).orEmpty().flatMap { mismatches(shape.single(), it, "$path[]") }

        else -> {
            val type = shape.jsonPrimitive.content
            when {
                answer == null || answer is JsonNull -> if (type.endsWith("?")) emptyList() else listOf("$path is missing")
                (answer as JsonPrimitive).isString != type.startsWith("string") -> listOf("$path isn't a $type")
                else -> emptyList()
            }
        }
    }
}
