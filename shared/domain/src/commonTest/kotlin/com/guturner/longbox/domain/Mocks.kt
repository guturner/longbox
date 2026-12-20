package com.guturner.longbox.domain

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookAliasRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class MockComicBookCollectionRepository(initial: List<ComicBookCollectionEntry> = emptyList()) :
    ComicBookCollectionRepository,
    ComicBookScanRepository {
    val entries = MutableStateFlow(initial)
    val scanned = mutableListOf<ComicBookBarcode>()

    /** What fetching the collection again answers. */
    var refreshResult: Result<Unit> = Result.Success(Unit)

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries
    override suspend fun refreshComicBookCollection(): Result<Unit> = refreshResult

    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> {
        scanned += barcode

        val entry = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("s${scanned.size}"),
            barcode.fullBarcode,
            ComicBookCollectionEntryLifecycleState.PENDING,
            null,
            null,
            0,
        )
        entries.value += entry

        return Result.Success(entry)
    }

    /** Entries whose removal fails with this error instead of going through. */
    val removalErrors = mutableMapOf<ComicBookCollectionEntryId, ApplicationError>()

    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        removalErrors[id]?.let { return Result.Failure(it) }
        entries.value = entries.value.filterNot { it.id == id }
        return Result.Success(Unit)
    }
}

class MockComicBookBarcodeRepository(private val byCode: Map<String, ComicBook>) : ComicBookBarcodeRepository {
    val queried = mutableListOf<String>()

    override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
        queried += barcode
        return Result.Success(byCode[barcode])
    }
}

/** Serves [containers] as the cached container list; the use cases under test only read it. */
class MockContainerRepository(initial: List<Container> = emptyList()) : ContainerRepository {
    val containers = MutableStateFlow(initial)

    /** Every divider added: (box, draft, position). */
    val addedDividers = mutableListOf<Triple<ContainerId, ComicBookDividerDraft, Int>>()

    /** Every divider changed: (box, divider, draft). */
    val updatedDividers = mutableListOf<Triple<ContainerId, ComicBookDividerId, ComicBookDividerDraft>>()

    override suspend fun addDivider(
        id: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container> {
        addedDividers += Triple(id, draft, position)
        return changeDividers(id) { it + ComicBookDivider(ComicBookDividerId("d${addedDividers.size}"), draft.title, draft.color, position) }
    }

    override suspend fun updateDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        draft: ComicBookDividerDraft,
    ): Result<Container> {
        updatedDividers += Triple(id, dividerId, draft)
        return changeDividers(id) { dividers -> dividers.map { if (it.id == dividerId) it.copy(title = draft.title, color = draft.color) else it } }
    }

    override suspend fun moveDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        position: Int,
    ): Result<Container> = changeDividers(id) { dividers -> dividers.map { if (it.id == dividerId) it.copy(position = position) else it } }

    override suspend fun removeDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container> = changeDividers(id) { dividers -> dividers.filterNot { it.id == dividerId } }

    private fun changeDividers(
        id: ContainerId,
        change: (List<ComicBookDivider>) -> List<ComicBookDivider>,
    ): Result<Container> {
        val container = containers.value.firstOrNull { it.id == id } ?: return Result.Failure(ApplicationError.NotFound)
        val updated = container.copy(dividers = change(container.dividers))
        containers.value = containers.value.map { if (it.id == id) updated else it }
        return Result.Success(updated)
    }

    override fun observeContainers(): Flow<List<Container>> = containers
    override suspend fun refreshContainers(): Result<Unit> = Result.Success(Unit)
    override suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String?,
    ): Result<Container> = error("not used")
    override suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container> = error("not used")
    override suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> = error("not used")
    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = error("not used")
    override suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> = error("not used")
    override suspend fun deleteContainer(id: ContainerId): Result<Unit> = error("not used")
    override fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec> = error("not used")
    override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> = error("not used")
    override suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> = error("not used")
    override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> =
        error("not used")
    override fun observeContainerSlotMap(): Flow<List<String?>> = error("not used")
    override suspend fun updateContainerSlotMap(map: List<String?>) = error("not used")
}

/** The user's arcs list in memory; records what was saved, attached and detached. */
class MockUserStoryArcRepository(initial: List<UserStoryArc> = emptyList()) : UserStoryArcRepository {
    val arcs = MutableStateFlow(initial)
    val created = mutableListOf<UserStoryArcDraft>()
    val updated = mutableListOf<Pair<UserStoryArcId, UserStoryArcDraft>>()
    val attached = mutableListOf<Pair<UserStoryArcId, List<ComicBookCollectionEntryId>>>()
    val detached = mutableListOf<Pair<UserStoryArcId, ComicBookCollectionEntryId>>()

    /** Detaching these comics fails, as when the server can't be reached. */
    var failingDetaches = emptySet<ComicBookCollectionEntryId>()

    /** How many times the list was fetched again. */
    var refreshes = 0

    override fun observeArcs(): Flow<List<UserStoryArc>> = arcs
    override suspend fun refreshArcs(): Result<Unit> {
        refreshes++
        return Result.Success(Unit)
    }
    override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> {
        created += draft
        val arc = UserStoryArc(UserStoryArcId("arc-${created.size}"), draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId, draft.alias)
        arcs.value += arc
        return Result.Success(arc)
    }
    override suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        updated += id to draft
        return Result.Success(UserStoryArc(id, draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId))
    }
    override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> = error("not used")
    override suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit> {
        attached += id to entryIds
        return Result.Success(Unit)
    }
    override suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit> {
        detached += id to entryId
        return if (entryId in failingDetaches) Result.Failure(ApplicationError.Offline) else Result.Success(Unit)
    }
    override fun observeSort(): Flow<UserStoryArcSort> = error("not used")
    override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> = error("not used")
}

/** The user's comic aliases in memory (FEAT-48); records what was saved. Set [failure] to fail every save. */
class MockComicBookAliasRepository : ComicBookAliasRepository {
    val saved = mutableListOf<Pair<ComicBookId, ComicBookAlias>>()
    var failure: ApplicationError? = null

    override suspend fun saveAlias(
        comicBookId: ComicBookId,
        alias: ComicBookAlias,
    ): Result<Unit> {
        failure?.let { return Result.Failure(it) }
        saved += comicBookId to alias
        return Result.Success(Unit)
    }
}

/** One provider of summaries and arcs: [known] is its cache, [lookups] what asking it finds (FEAT-45). */
class MockIssueDetailsRepository(override val source: IntegrationId) : IssueDetailsRepository {
    val known = mutableMapOf<ComicBookId, IssueDetails>()
    val lookups = mutableMapOf<ComicBookId, IssueDetails>()
    val lookedUp = mutableListOf<ComicBookId>()
    var failure: ApplicationError? = null

    override suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails> =
        known.filterKeys { id -> comicBooks.any { it.id == id } }

    override suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails> {
        lookedUp += comicBook.id
        failure?.let { return Result.Failure(it) }
        return Result.Success(known[comicBook.id] ?: lookups[comicBook.id] ?: IssueDetails.NONE)
    }
}

/** One catalog's arcs in memory; set [failure] to make every call fail. */
class MockStoryArcCatalogRepository(override val source: IntegrationId) : StoryArcCatalogRepository {
    val arcs = mutableListOf<StoryArc>()
    val searches = mutableListOf<String>()
    var failure: ApplicationError? = null

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> {
        failure?.let { return Result.Failure(it) }
        return arcs.firstOrNull { it.id == id }?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        searches += query
        failure?.let { return Result.Failure(it) }
        return Result.Success(arcs.filter { it.name.contains(query, ignoreCase = true) }.map { StoryArcRef(it.id, it.name) })
    }
}
