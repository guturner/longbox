package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How comics, arcs and creators from the catalogs are kept in the `payload` columns (`catalog_issue`,
 * `catalog_arc`, `catalog_creator`, `integration_story_arc`). This is the database's own format, not the
 * API's, so the HTTP contract can change without a data migration. Field names match the rows already saved.
 */
object CatalogRecords {
    private val json = Json { ignoreUnknownKeys = true }

    fun encodeComicBook(comicBook: ComicBook): String = json.encodeToString(ComicBookRecord.serializer(), comicBook.asRecord())

    fun decodeComicBook(payload: String): ComicBook = json.decodeFromString(ComicBookRecord.serializer(), payload).asComicBook()

    fun encodeStoryArc(arc: StoryArc): String = json.encodeToString(StoryArcRecord.serializer(), arc.asRecord())

    fun decodeStoryArc(payload: String): StoryArc = json.decodeFromString(StoryArcRecord.serializer(), payload).asStoryArc()

    fun encodeComicBookCreator(creator: ComicBookCreator): String = json.encodeToString(ComicBookCreatorRecord.serializer(), creator.asRecord())

    fun decodeComicBookCreator(payload: String): ComicBookCreator = json.decodeFromString(ComicBookCreatorRecord.serializer(), payload).asComicBookCreator()

    fun encodeStoryArcRefs(arcs: List<StoryArcRef>): String = json.encodeToString(StoryArcRefRecord.serializer().list(), arcs.map { it.asRecord() })

    fun decodeStoryArcRefs(payload: String): List<StoryArcRef> = json.decodeFromString(StoryArcRefRecord.serializer().list(), payload).map {
        it.asStoryArcRef()
    }

    fun encodeCharacterRefs(characters: List<CharacterRef>): String =
        json.encodeToString(CharacterRefRecord.serializer().list(), characters.map { it.asRecord() })

    fun decodeCharacterRefs(payload: String): List<CharacterRef> = json.decodeFromString(CharacterRefRecord.serializer().list(), payload).map {
        it.asCharacterRef()
    }

    private fun <T> kotlinx.serialization.KSerializer<T>.list() = kotlinx.serialization.builtins.ListSerializer(this)
}

@Serializable
internal data class ComicBookRecord(
    val id: Long,
    val publisher: PublisherRecord,
    val series: SeriesRecord,
    @SerialName("number") val issueNumber: String,
    val title: String? = null,
    val coverDate: String? = null,
    val storeDate: String? = null,
    val summary: String? = null,
    val coverA: CoverRecord,
    val variantCovers: List<CoverRecord> = emptyList(),
    val credits: List<CreditRecord> = emptyList(),
    val storyArcs: List<StoryArcRefRecord> = emptyList(),
    val upc: String? = null,
    val characters: List<CharacterRefRecord>? = null,
)

@Serializable
internal data class PublisherRecord(
    val id: Long,
    val name: String,
)

@Serializable
internal data class SeriesRecord(
    val id: Long,
    val name: String,
    val sortName: String,
    val volume: Int,
    val yearBegan: Int,
)

@Serializable
internal data class CoverRecord(
    val name: String,
    val imageUrl: String? = null,
    val upc: String? = null,
)

@Serializable
internal data class CreditRecord(
    @SerialName("creator") val comicBookCreator: CreatorRefRecord,
    val roles: List<String>,
)

@Serializable
internal data class CreatorRefRecord(
    val id: Long,
    val name: String,
)

@Serializable
internal data class StoryArcRefRecord(
    val id: Long,
    val name: String,
    val source: String? = null,
)

@Serializable
internal data class CharacterRefRecord(
    val id: Long,
    val name: String,
    val source: String? = null,
)

@Serializable
internal data class StoryArcRecord(
    val id: Long,
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    val source: String? = null,
)

@Serializable
internal data class ComicBookCreatorRecord(
    val id: Long,
    val name: String,
    val bio: String? = null,
    val imageUrl: String? = null,
    @SerialName("birth") val birthDate: String? = null,
    @SerialName("death") val deathDate: String? = null,
)

private fun ComicBook.asRecord() = ComicBookRecord(
    id = id.value,
    publisher = PublisherRecord(publisher.id.value, publisher.name),
    series = with(series) { SeriesRecord(id.value, name, sortName, volume, yearBegan) },
    issueNumber = issueNumber.raw,
    title = title,
    coverDate = coverDate?.toString(),
    storeDate = storeDate?.toString(),
    summary = summary,
    coverA = coverA.asRecord(),
    variantCovers = variantCovers.map { it.asRecord() },
    credits = credits.map { CreditRecord(CreatorRefRecord(it.comicBookCreator.id.value, it.comicBookCreator.name), it.roles.map { role -> role.name }) },
    storyArcs = storyArcs.map { it.asRecord() },
    upc = upc,
    characters = characters?.map { it.asRecord() },
)

private fun ComicBookRecord.asComicBook() = ComicBook(
    id = ComicBookId(id),
    publisher = ComicBookPublisher(PublisherId(publisher.id), publisher.name),
    series = with(series) { ComicBookSeries(ComicBookSeriesId(id), name, sortName, volume, yearBegan) },
    issueNumber = ComicBookIssueNumber(issueNumber),
    title = title,
    coverDate = coverDate?.let(CalendarDate::parse),
    storeDate = storeDate?.let(CalendarDate::parse),
    summary = summary,
    coverA = coverA.asComicBookCover(),
    variantCovers = variantCovers.map { it.asComicBookCover() },
    credits = credits.map { credit ->
        ComicBookCreatorCredit(
            comicBookCreator = ComicBookCreatorRef(ComicBookCreatorId(credit.comicBookCreator.id), credit.comicBookCreator.name),
            roles = credit.roles.mapNotNull { role -> ComicBookCreatorRole.entries.firstOrNull { it.name == role } }.toSet(),
        )
    },
    storyArcs = storyArcs.map { it.asStoryArcRef() },
    upc = upc,
    characters = characters?.map { it.asCharacterRef() },
)

private fun ComicBookCover.asRecord() = CoverRecord(name, imageUrl, upc)

private fun CoverRecord.asComicBookCover() = ComicBookCover(name, imageUrl, upc)

private fun StoryArcRef.asRecord() = StoryArcRefRecord(id.value, name, id.sourceName)

private fun StoryArcRefRecord.asStoryArcRef() = StoryArcRef(StoryArcId.of(id, source), name)

private fun CharacterRef.asRecord() = CharacterRefRecord(id.value, name, id.sourceName)

private fun CharacterRefRecord.asCharacterRef() = CharacterRef(CharacterId.of(id, source), name)

private fun StoryArc.asRecord() = StoryArcRecord(id.value, name, description, imageUrl, id.sourceName)

private fun StoryArcRecord.asStoryArc() = StoryArc(StoryArcId.of(id, source), name, description, imageUrl)

private fun ComicBookCreator.asRecord() = ComicBookCreatorRecord(id.value, name, bio, imageUrl, birthDate?.toString(), deathDate?.toString())

private fun ComicBookCreatorRecord.asComicBookCreator() = ComicBookCreator(
    ComicBookCreatorId(id),
    name,
    bio,
    imageUrl,
    birthDate?.let(CalendarDate::parse),
    deathDate?.let(CalendarDate::parse),
)
