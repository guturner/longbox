package com.guturner.longbox.data.sorting.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.sorting.dtos.ComicBookDividerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.dtos.LibrarySortDto
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerEntrySortRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLayoutRequest
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.data.sorting.entities.CachedContainers
import com.guturner.longbox.data.sorting.entities.PendingShelfLayout
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.domain.tasking.constants.AsyncTaskStatus
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineFirstContainerRepositoryTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private val json = Json { ignoreUnknownKeys = true }

    /** The account's containers as the server has them; the same for every device. */
    private var serverContainers = listOf(container("a", sortOrder = 1, createdAt = 1), container("b", sortOrder = 2, createdAt = 2))
    private var online = true

    /** The account's whole-library order as the server has it (FIX-99); null for a server older than that, which sends none. */
    private var serverLibrarySort: LibrarySortDto? = LibrarySortDto()

    /** When set, the server answers library order saves with this status instead of saving. */
    private var librarySortFailure: HttpStatusCode? = null
    private val layoutRequests = mutableListOf<UpdateContainerLayoutRequest>()

    /** "<method> <path after the box id>" for every request about a box's dividers. */
    private val dividerRequests = mutableListOf<String>()

    /** When set, the server answers layout saves with this status instead of saving. */
    private var layoutFailure: HttpStatusCode? = null

    /** When set, the server answers layout saves with 200 and a body that isn't a container list. */
    private var garbleLayoutResponse = false

    /** When set, the next layout save reaches the server, completes [layoutArrived] and waits for [releaseLayout]. */
    private var holdNextLayout = false
    private val layoutArrived = CompletableDeferred<Unit>()
    private val releaseLayout = CompletableDeferred<Unit>()

    private val engine = MockEngine { request -> server(request) }

    private fun newRepo(store: InMemoryKeyValueStore = InMemoryKeyValueStore()) =
        OfflineFirstContainerRepository(LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession), store, scope) { 0L }

    private suspend fun OfflineFirstContainerRepository.slots() = observeContainerSlotMap().first()

    @Test
    fun testRefreshShowsTheLayoutSavedForTheAccount() = runTest {
        // Given — arranged on another device
        serverContainers = listOf(container("a", sortOrder = 3, createdAt = 1), container("b", sortOrder = 1, createdAt = 2))
        val repo = newRepo()

        // When
        repo.refreshContainers()

        // Then
        assertEquals(listOf("b", null, "a"), repo.slots())
    }

    @Test
    fun testContainersSayWhenTheServerCountedThem() = runTest {
        // Given
        var now = 1_000L
        val client = LongboxApiClient(engine, "http://longbox.test", SessionTransport.CookieSession)
        val repo = OfflineFirstContainerRepository(client, InMemoryKeyValueStore(), scope) { now }

        // When
        repo.refreshContainers()

        // Then
        assertEquals(listOf<Long?>(1_000, 1_000), repo.observeContainers().first().map { it.countedAtEpochMillis })

        // When: fetched again later
        now = 2_000
        repo.refreshContainers()

        // Then
        assertEquals(listOf<Long?>(2_000, 2_000), repo.observeContainers().first().map { it.countedAtEpochMillis })
    }

    @Test
    fun testMovingAContainerSavesTheLayoutForTheAccount() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshContainers()

        // When
        repo.updateContainerSlotMap(listOf("b", null, "a"))

        // Then
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b", null, "a"))), layoutRequests)
        assertEquals(listOf("b", null, "a"), repo.slots())
        assertEquals(mapOf("a" to 3, "b" to 1), serverContainers.associate { it.id to it.sortOrder })
    }

    @Test
    fun testAnotherDeviceSeesTheMoveOnRefresh() = runTest {
        // Given
        val phone = newRepo()
        val desktop = newRepo()
        phone.refreshContainers()
        desktop.refreshContainers()

        // When
        phone.updateContainerSlotMap(listOf(null, "a", "b"))
        desktop.refreshContainers()

        // Then
        assertEquals(listOf(null, "a", "b"), desktop.slots())
    }

    @Test
    fun testAMoveMadeOfflineStaysOnScreenAndIsSavedOnTheNextRefresh() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val repo = newRepo(store)
        repo.refreshContainers()
        online = false

        // When
        repo.updateContainerSlotMap(listOf("b", "a"))
        val offlineRefresh = repo.refreshContainers()

        // Then: still shown, and kept for later
        assertEquals(Result.Failure(ApplicationError.Offline), offlineRefresh)
        assertEquals(listOf("b", "a"), repo.slots())
        assertTrue(layoutRequests.isEmpty())

        // When — back home
        online = true
        repo.refreshContainers()

        // Then
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b", "a"))), layoutRequests)
        assertEquals(mapOf("a" to 2, "b" to 1), serverContainers.associate { it.id to it.sortOrder })
        assertNull(store.read(LocalStoreKeys.PENDING_SHELF_LAYOUT))
    }

    @Test
    fun testAPendingMoveSurvivesARestart() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        newRepo(store).refreshContainers()
        online = false
        newRepo(store).updateContainerSlotMap(listOf("b", "a"))
        online = true

        // When — the app starts again
        val restarted = newRepo(store)
        restarted.refreshContainers()

        // Then
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b", "a"))), layoutRequests)
        assertEquals(listOf("b", "a"), restarted.slots())
    }

    @Test
    fun testALayoutFromBeforeSyncingIsCarriedOverOnce() = runTest {
        // Given — a layout this device kept for itself before layouts synced
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.LEGACY_SLOT_MAP, """[null,"b","a"]""")
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then: offered only in case nobody has arranged the shelves yet
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf(null, "b", "a"), onlyIfUnarranged = true)), layoutRequests)
        assertEquals(listOf(null, "b", "a"), repo.slots())
        assertNull(store.read(LocalStoreKeys.LEGACY_SLOT_MAP))
    }

    @Test
    fun testALayoutFromBeforeSyncingYieldsToShelvesAlreadyArranged() = runTest {
        // Given — another device already carried its layout over
        serverContainers = listOf(container("a", sortOrder = 2, createdAt = 1), container("b", sortOrder = 1, createdAt = 2))
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.LEGACY_SLOT_MAP, """["a",null,"b"]""")
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then
        assertEquals(listOf("b", "a"), repo.slots())
    }

    @Test
    fun testARejectedLayoutIsDropped() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val repo = newRepo(store)
        repo.refreshContainers()

        // When — the server refuses it outright
        repo.updateContainerSlotMap(listOf("a", "a"))

        // Then: back to the server's layout, and not retried
        assertIs<Result.Success<Unit>>(repo.refreshContainers())
        assertEquals(listOf("a", "b"), repo.slots())
        assertNull(store.read(LocalStoreKeys.PENDING_SHELF_LAYOUT))
        assertEquals(1, layoutRequests.size)
    }

    @Test
    fun testMovingBeforeTheFirstRefreshStillSaves() = runTest {
        // Given — nothing cached yet
        val repo = newRepo()

        // When
        repo.updateContainerSlotMap(listOf("b", "a"))

        // Then: the server's answer fills the cache
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b", "a"))), layoutRequests)
        assertEquals(listOf("b", "a"), repo.slots())
    }

    @Test
    fun testAMoveTheServerFailsToSaveStaysOnScreenAndPending() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val repo = newRepo(store)
        repo.refreshContainers()
        layoutFailure = HttpStatusCode.InternalServerError

        // When — the save fails, but the server still answers reads
        repo.updateContainerSlotMap(listOf("b", "a"))
        val refreshed = repo.refreshContainers()

        // Then: the fetched containers wear the pending layout rather than snapping back
        assertIs<Result.Success<Unit>>(refreshed)
        assertEquals(listOf("b", "a"), repo.slots())
        assertEquals(mapOf("a" to 1, "b" to 2), serverContainers.associate { it.id to it.sortOrder })
        assertEquals(PendingShelfLayout(listOf("b", "a")), store.pending())

        // When — the server recovers
        layoutFailure = null
        repo.refreshContainers()

        // Then
        assertEquals(mapOf("a" to 2, "b" to 1), serverContainers.associate { it.id to it.sortOrder })
        assertNull(store.read(LocalStoreKeys.PENDING_SHELF_LAYOUT))
    }

    @Test
    fun testAnUnreadableSaveResponseKeepsTheMovePending() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val repo = newRepo(store)
        repo.refreshContainers()
        garbleLayoutResponse = true

        // When
        repo.updateContainerSlotMap(listOf("b", "a"))

        // Then
        assertEquals(listOf("b", "a"), repo.slots())
        assertEquals(PendingShelfLayout(listOf("b", "a")), store.pending())
    }

    @Test
    fun testQuickMovesAreSavedInOrderAndOnlyTheLatestWaitingOneIsSent() = runTest {
        // Given — the first save is held at the server
        val repo = newRepo()
        repo.refreshContainers()
        holdNextLayout = true
        val first = launch { repo.updateContainerSlotMap(listOf("b", "a")) }
        layoutArrived.await()

        // When — two more moves queue up behind it
        val second = launch { repo.updateContainerSlotMap(listOf(null, "a", "b")) }
        val third = launch { repo.updateContainerSlotMap(listOf("a", null, "b")) }
        testScheduler.runCurrent()
        releaseLayout.complete(Unit)
        first.join()
        second.join()
        third.join()

        // Then: the replaced second move is never sent, and the server ends on the last one
        assertEquals(
            listOf(UpdateContainerLayoutRequest(listOf("b", "a")), UpdateContainerLayoutRequest(listOf("a", null, "b"))),
            layoutRequests,
        )
        assertEquals(mapOf("a" to 1, "b" to 3), serverContainers.associate { it.id to it.sortOrder })
        assertEquals(listOf("a", null, "b"), repo.slots())
    }

    @Test
    fun testANewContainerTakesTheSlotTheServerGaveIt() = runTest {
        // Given — slot 2 is empty
        serverContainers = listOf(container("a", sortOrder = 1, createdAt = 1), container("b", sortOrder = 3, createdAt = 2))
        val repo = newRepo()
        repo.refreshContainers()

        // When
        val created = repo.createContainer("C", ContainerKind.LONG_BOX)

        // Then
        assertIs<Result.Success<*>>(created)
        assertEquals(listOf("a", "c", "b"), repo.slots())
    }

    @Test
    fun testTheFirstContainerFillsAnEmptyCache() = runTest {
        // Given
        serverContainers = emptyList()
        val repo = newRepo()

        // When
        repo.createContainer("C", ContainerKind.STACK)

        // Then
        assertEquals(listOf<String?>("c"), repo.slots())
    }

    @Test
    fun testADeletedContainerLeavesItsSlotEmpty() = runTest {
        // Given
        serverContainers = listOf(
            container("a", sortOrder = 1, createdAt = 1),
            container("b", sortOrder = 2, createdAt = 2),
            container("c", sortOrder = 3, createdAt = 3),
        )
        val repo = newRepo()
        repo.refreshContainers()

        // When
        val deleted = repo.deleteContainer(ContainerId("b"))

        // Then
        assertIs<Result.Success<Unit>>(deleted)
        assertEquals(listOf("a", null, "c"), repo.slots())
    }

    @Test
    fun testALayoutFromBeforeSyncingShowsBeforeTheFirstRefresh() = runTest {
        // Given — containers cached by the old version, and its local layout
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.CONTAINERS, json.encodeToString(CachedContainers.serializer(), CachedContainers(serverContainers, 0)))
        store.write(LocalStoreKeys.LEGACY_SLOT_MAP, """["b",null,"a"]""")

        // When — the app starts, still away from home
        online = false
        val repo = newRepo(store)

        // Then
        assertEquals(listOf("b", null, "a"), repo.slots())
        assertEquals(PendingShelfLayout(listOf("b", null, "a"), onlyIfUnarranged = true), store.pending())
    }

    @Test
    fun testAContainersComicOrderIsSavedForEveryDevice() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshContainers()
        val sort = ComicBookCollectionSortSpec(
            listOf(
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
                ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER, false),
            ),
        )

        // When
        val result = repo.updateContainerEntrySort(ContainerId("a"), sort)

        // Then: shown here at once, and on another device once it refreshes
        assertEquals(sort, assertIs<Result.Success<Container>>(result).value.entrySort)
        assertEquals(sort, repo.observeContainers().first().single { it.id == ContainerId("a") }.entrySort)
        val otherDevice = newRepo()
        otherDevice.refreshContainers()
        assertEquals(sort, otherDevice.observeContainers().first().single { it.id == ContainerId("a") }.entrySort)
    }

    @Test
    fun testTheLibrarysOrderIsSavedForEveryDevice() = runTest {
        // Given (FIX-99)
        val phone = newRepo()
        val desktop = newRepo()

        // When
        val result = phone.updateLibrarySort(titleZToA)
        desktop.refreshContainers()

        // Then: shown here at once, and on another device once it refreshes
        assertEquals(Result.Success(Unit), result)
        assertEquals(LibrarySortDto(listOf(EntrySortLevelDto("TITLE", ascending = false))), serverLibrarySort)
        assertEquals(titleZToA, phone.observeLibrarySort().first())
        assertEquals(titleZToA, desktop.observeLibrarySort().first())
    }

    @Test
    fun testTheLibrarysOrderIsKeptOnTheDeviceForAwayFromHome() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        newRepo(store).updateLibrarySort(titleZToA)
        online = false

        // When: the app opens again, away from home
        val reopened = newRepo(store)

        // Then
        assertEquals(titleZToA, reopened.observeLibrarySort().first())
    }

    @Test
    fun testALibraryOrderThatCannotBeSavedGoesBack() = runTest {
        // Given
        val repo = newRepo()
        repo.updateLibrarySort(titleZToA)
        librarySortFailure = HttpStatusCode.InternalServerError

        // When
        val result = repo.updateLibrarySort(ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER))))

        // Then
        assertIs<Result.Failure>(result)
        assertEquals(titleZToA, repo.observeLibrarySort().first())
    }

    @Test
    fun testALibraryOrderChosenOfflineGoesBack() = runTest {
        // Given
        val repo = newRepo()
        online = false

        // When
        val result = repo.updateLibrarySort(titleZToA)

        // Then
        assertIs<Result.Failure>(result)
        assertEquals(ComicBookCollectionSortSpec(), repo.observeLibrarySort().first())
    }

    @Test
    fun testAServerWithoutLibraryOrdersKeepsTheDevicesOrder() = runTest {
        // Given
        val repo = newRepo()
        repo.updateLibrarySort(titleZToA)
        serverLibrarySort = null

        // When
        repo.refreshContainers()

        // Then
        assertEquals(titleZToA, repo.observeLibrarySort().first())
    }

    @Test
    fun testSavingTheShelfLayoutKeepsTheLibrarysOrder() = runTest {
        // Given: the layout's answer carries no library order
        val repo = newRepo()
        repo.refreshContainers()
        repo.updateLibrarySort(titleZToA)

        // When
        repo.updateContainerSlotMap(listOf("b", "a"))

        // Then
        assertEquals(titleZToA, repo.observeLibrarySort().first())
    }

    @Test
    fun testAnotherDevicesClearedLibraryOrderClearsItHere() = runTest {
        // Given
        val phone = newRepo()
        val desktop = newRepo()
        phone.updateLibrarySort(titleZToA)
        desktop.refreshContainers()

        // When
        phone.updateLibrarySort(ComicBookCollectionSortSpec())
        desktop.refreshContainers()

        // Then
        assertEquals(ComicBookCollectionSortSpec(), desktop.observeLibrarySort().first())
    }

    @Test
    fun testDividersAreSavedForEveryDevice() = runTest {
        // Given (FEAT-47)
        val repo = newRepo()
        repo.refreshContainers()
        val a = ContainerId("a")

        // When
        val added = repo.addDivider(a, ComicBookDividerDraft("1.1 Owls", ComicBookDividerColor.PINK), position = 2)
        val id = assertIs<Result.Success<Container>>(added).value.dividers.single().id
        repo.updateDivider(a, id, ComicBookDividerDraft("1.2 Joker", ComicBookDividerColor.GREEN))
        val moved = repo.moveDivider(a, id, 5)

        // Then: shown here at once, and on another device once it refreshes
        val expected = ComicBookDivider(id, "1.2 Joker", ComicBookDividerColor.GREEN, 5)
        assertEquals(listOf(expected), assertIs<Result.Success<Container>>(moved).value.dividers)
        assertEquals(listOf(expected), repo.observeContainers().first().single { it.id == a }.dividers)
        val otherDevice = newRepo()
        otherDevice.refreshContainers()
        assertEquals(listOf(expected), otherDevice.observeContainers().first().single { it.id == a }.dividers)
        assertEquals(listOf("POST /dividers", "PUT /dividers/d1", "PUT /dividers/d1/position"), dividerRequests)

        // When
        val removed = repo.removeDivider(a, id)

        // Then
        assertEquals(emptyList(), assertIs<Result.Success<Container>>(removed).value.dividers)
        assertEquals(emptyList(), repo.observeContainers().first().single { it.id == a }.dividers)
    }

    @Test
    fun testADividerNeedsTheServer() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshContainers()
        online = false

        // When
        val result = repo.addDivider(ContainerId("a"), ComicBookDividerDraft(), position = 0)

        // Then
        assertEquals(ApplicationError.Offline, assertIs<Result.Failure>(result).error)
        assertEquals(emptyList(), repo.observeContainers().first().single { it.id == ContainerId("a") }.dividers)
    }

    @Test
    fun testAComicOrderThatCannotBeSavedIsReported() = runTest {
        // Given
        val repo = newRepo()
        repo.refreshContainers()
        online = false

        // When
        val sort = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE)))
        val result = repo.updateContainerEntrySort(ContainerId("a"), sort)

        // Then
        assertEquals(ApplicationError.Offline, assertIs<Result.Failure>(result).error)
        assertEquals(ComicBookCollectionSortSpec(), repo.observeContainers().first().single { it.id == ContainerId("a") }.entrySort)
    }

    @Test
    fun testShelvesCachedWhenTheyHeldThreeKeepTheirShelves() = runTest {
        // Given: cached when shelves held 3, so c (slot 4) was first on shelf 2
        val store = InMemoryKeyValueStore()
        val cached = listOf(
            container("a", sortOrder = 1, createdAt = 1),
            container("b", sortOrder = 2, createdAt = 2),
            container("c", sortOrder = 4, createdAt = 3),
        )
        store.write(LocalStoreKeys.LEGACY_CONTAINERS, json.encodeToString(CachedContainers.serializer(), CachedContainers(cached, 0)))

        // When: the app starts, still away from home
        online = false
        val repo = newRepo(store)

        // Then: c is still first on shelf 2, which now starts at slot 13
        assertEquals(listOf("a", "b") + List(10) { null } + "c", repo.slots())
        assertNull(store.read(LocalStoreKeys.LEGACY_CONTAINERS))
    }

    @Test
    fun testAMoveNotYetSavedWhenShelvesHeldThreeIsSavedOnItsShelf() = runTest {
        // Given: a moved to shelf 2 while offline, when shelves held 3
        val store = InMemoryKeyValueStore()
        val pending = PendingShelfLayout(listOf("b", null, null, "a"))
        store.write(LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT, json.encodeToString(PendingShelfLayout.serializer(), pending))
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b") + List(11) { null } + "a", onlyIfUnarranged = false)), layoutRequests)
        assertNull(store.read(LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT))
    }

    @Test
    fun testShelvesCachedWhenTheyHeldSixKeepTheirShelves() = runTest {
        // Given: cached when shelves held 6 (FEAT-34), so c (slot 7) was first on shelf 2 and d last on it
        val store = InMemoryKeyValueStore()
        val cached = listOf(
            container("a", sortOrder = 1, createdAt = 1),
            container("b", sortOrder = 6, createdAt = 2),
            container("c", sortOrder = 7, createdAt = 3),
            container("d", sortOrder = 12, createdAt = 4),
        )
        store.write(LocalStoreKeys.SIX_SLOT_CONTAINERS, json.encodeToString(CachedContainers.serializer(), CachedContainers(cached, 0)))

        // When: the app starts, still away from home (FEAT-50)
        online = false
        val repo = newRepo(store)

        // Then: b still ends shelf 1's first six, and shelf 2 now starts at slot 13
        assertEquals(listOf("a", null, null, null, null, "b") + List(6) { null } + listOf("c", null, null, null, null, "d"), repo.slots())
        assertNull(store.read(LocalStoreKeys.SIX_SLOT_CONTAINERS))
        assertEquals(4, json.decodeFromString(CachedContainers.serializer(), store.read(LocalStoreKeys.CONTAINERS)!!).containers.size)
    }

    @Test
    fun testAMoveNotYetSavedWhenShelvesHeldSixIsSavedOnItsShelf() = runTest {
        // Given: a moved to the start of shelf 2 while offline, when shelves held 6
        val store = InMemoryKeyValueStore()
        val pending = PendingShelfLayout(listOf("b", null, null, null, null, null, "a"))
        store.write(LocalStoreKeys.SIX_SLOT_PENDING_SHELF_LAYOUT, json.encodeToString(PendingShelfLayout.serializer(), pending))
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then: saved where it was meant to go, not part way along shelf 1
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b") + List(11) { null } + "a", onlyIfUnarranged = false)), layoutRequests)
        assertNull(store.read(LocalStoreKeys.SIX_SLOT_PENDING_SHELF_LAYOUT))
    }

    @Test
    fun testTheNewestNarrowerCacheWinsAndEveryOldOneIsDeleted() = runTest {
        // Given: a device that kept a cache from both 3-wide and 6-wide shelves
        val store = InMemoryKeyValueStore()
        val sixWide = listOf(container("a", sortOrder = 7, createdAt = 1))
        val threeWide = listOf(container("a", sortOrder = 2, createdAt = 1))
        store.write(LocalStoreKeys.SIX_SLOT_CONTAINERS, json.encodeToString(CachedContainers.serializer(), CachedContainers(sixWide, 0)))
        store.write(LocalStoreKeys.LEGACY_CONTAINERS, json.encodeToString(CachedContainers.serializer(), CachedContainers(threeWide, 0)))
        store.write(LocalStoreKeys.SIX_SLOT_PENDING_SHELF_LAYOUT, json.encodeToString(PendingShelfLayout.serializer(), PendingShelfLayout(listOf(null, "a"))))
        store.write(LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT, json.encodeToString(PendingShelfLayout.serializer(), PendingShelfLayout(listOf("a"))))

        // When
        online = false
        val repo = newRepo(store)

        // Then: the 6-wide ones, widened (a was first on shelf 2); neither old key is left behind
        assertEquals(List(12) { null } + "a", repo.slots())
        assertEquals(listOf(null, "a"), json.decodeFromString(PendingShelfLayout.serializer(), store.read(LocalStoreKeys.PENDING_SHELF_LAYOUT)!!).slots)
        listOf(
            LocalStoreKeys.SIX_SLOT_CONTAINERS,
            LocalStoreKeys.LEGACY_CONTAINERS,
            LocalStoreKeys.SIX_SLOT_PENDING_SHELF_LAYOUT,
            LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT,
        ).forEach { assertNull(store.read(it), it) }
    }

    @Test
    fun testACurrentCacheWinsOverANarrowerOneLeftBehind() = runTest {
        // Given: already on 12-wide shelves, with a stale 6-wide cache left over
        val store = InMemoryKeyValueStore()
        store.write(
            LocalStoreKeys.CONTAINERS,
            json.encodeToString(CachedContainers.serializer(), CachedContainers(listOf(container("a", sortOrder = 2, createdAt = 1)), 0)),
        )
        store.write(
            LocalStoreKeys.SIX_SLOT_CONTAINERS,
            json.encodeToString(CachedContainers.serializer(), CachedContainers(listOf(container("a", sortOrder = 7, createdAt = 1)), 0)),
        )

        // When
        online = false
        val repo = newRepo(store)

        // Then: the current one shows, and the stale one is cleared out
        assertEquals(listOf(null, "a"), repo.slots())
        assertNull(store.read(LocalStoreKeys.SIX_SLOT_CONTAINERS))
    }

    @Test
    fun testALayoutFromBeforeSyncingKeepsItsShelves() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.LEGACY_SLOT_MAP, """["b",null,null,"a"]""")
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b") + List(11) { null } + "a", onlyIfUnarranged = true)), layoutRequests)
    }

    @Test
    fun testAnUnreadableCacheFromWhenShelvesHeldThreeIsDiscarded() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.LEGACY_CONTAINERS, "not a cache")
        store.write(LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT, "not a layout")
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then
        assertTrue(layoutRequests.isEmpty())
        assertEquals(listOf("a", "b"), repo.slots())
        assertNull(store.read(LocalStoreKeys.LEGACY_CONTAINERS))
        assertNull(store.read(LocalStoreKeys.LEGACY_PENDING_SHELF_LAYOUT))
    }

    @Test
    fun testAnUnreadableLayoutFromBeforeSyncingIsDiscarded() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.LEGACY_SLOT_MAP, "not a layout")
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then
        assertTrue(layoutRequests.isEmpty())
        assertNull(store.read(LocalStoreKeys.LEGACY_SLOT_MAP))
        assertEquals(listOf("a", "b"), repo.slots())
    }

    @Test
    fun testALayoutFromBeforeSyncingNeverReplacesAPendingMove() = runTest {
        // Given — a move made on this version is still waiting to be saved
        val store = InMemoryKeyValueStore()
        store.write(LocalStoreKeys.PENDING_SHELF_LAYOUT, json.encodeToString(PendingShelfLayout.serializer(), PendingShelfLayout(listOf("b", "a"))))
        store.write(LocalStoreKeys.LEGACY_SLOT_MAP, """[null,"a","b"]""")
        val repo = newRepo(store)

        // When
        repo.refreshContainers()

        // Then
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b", "a"))), layoutRequests)
        assertNull(store.read(LocalStoreKeys.LEGACY_SLOT_MAP))
    }

    private val titleZToA = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

    private suspend fun InMemoryKeyValueStore.pending() =
        read(LocalStoreKeys.PENDING_SHELF_LAYOUT)?.let { json.decodeFromString(PendingShelfLayout.serializer(), it) }

    private fun container(
        id: String,
        sortOrder: Int,
        createdAt: Long,
    ) = ContainerDto(id = id, name = id.uppercase(), kind = "LONG_BOX", entryCount = 0, createdAtEpochMillis = createdAt, sortOrder = sortOrder)

    private suspend fun MockRequestHandleScope.server(request: HttpRequestData): HttpResponseData {
        check(online) { "unreachable" }
        val path = request.url.encodedPath
        return when {
            request.method == HttpMethod.Get && path == "$API_V1/containers" -> containers(withLibrarySort = true)

            request.method == HttpMethod.Put && path == "$API_V1/containers/library-sort" -> {
                librarySortFailure?.let { return respond("", it) }
                val body = json.decodeFromString(LibrarySortDto.serializer(), (request.body as TextContent).text)
                serverLibrarySort = body
                respond(json.encodeToString(LibrarySortDto.serializer(), body), HttpStatusCode.OK, jsonHeaders)
            }

            request.method == HttpMethod.Post && path == "$API_V1/containers" -> {
                val body = json.decodeFromString(CreateContainerRequest.serializer(), (request.body as TextContent).text)
                val taken = serverContainers.map { it.sortOrder }.toSet()
                val created = ContainerDto(
                    id = body.name.lowercase(),
                    name = body.name,
                    kind = body.kind,
                    entryCount = 0,
                    createdAtEpochMillis = serverContainers.size + 1L,
                    sortOrder = generateSequence(1) { it + 1 }.first { it !in taken },
                )
                serverContainers = serverContainers + created
                respond(json.encodeToString(ContainerDto.serializer(), created), HttpStatusCode.Created, jsonHeaders)
            }

            request.method == HttpMethod.Put && path.endsWith("/entry-sort") -> {
                val body = json.decodeFromString(UpdateContainerEntrySortRequest.serializer(), (request.body as TextContent).text)
                val id = path.removeSuffix("/entry-sort").substringAfterLast('/')
                serverContainers = serverContainers.map { if (it.id == id) it.copy(entrySort = body.levels) else it }
                respond(json.encodeToString(ContainerDto.serializer(), serverContainers.single { it.id == id }), HttpStatusCode.OK, jsonHeaders)
            }

            // A box's dividers (FEAT-47): each change answers the box as it now stands.
            "/dividers" in path -> {
                val id = path.removePrefix("$API_V1/containers/").substringBefore('/')
                val dividerId = path.substringAfter("/dividers").removePrefix("/").substringBefore('/')
                dividerRequests += "${request.method.value} ${path.substringAfter("/containers/$id")}"
                val dividers = serverContainers.single { it.id == id }.dividers
                val changed = when (request.method) {
                    HttpMethod.Post -> {
                        val body = json.decodeFromString(SaveComicBookDividerRequest.serializer(), (request.body as TextContent).text)
                        dividers + ComicBookDividerDto("d${dividers.size + 1}", body.title, body.color, body.position)
                    }

                    HttpMethod.Delete -> dividers.filterNot { it.id == dividerId }

                    else -> if (path.endsWith("/position")) {
                        val body = json.decodeFromString(MoveComicBookDividerRequest.serializer(), (request.body as TextContent).text)
                        dividers.map { if (it.id == dividerId) it.copy(position = body.position) else it }
                    } else {
                        val body = json.decodeFromString(SaveComicBookDividerRequest.serializer(), (request.body as TextContent).text)
                        dividers.map { if (it.id == dividerId) it.copy(title = body.title, color = body.color) else it }
                    }
                }
                serverContainers = serverContainers.map { if (it.id == id) it.copy(dividers = changed) else it }
                respond(json.encodeToString(ContainerDto.serializer(), serverContainers.single { it.id == id }), HttpStatusCode.OK, jsonHeaders)
            }

            request.method == HttpMethod.Delete && path.startsWith("$API_V1/containers/") -> {
                serverContainers = serverContainers.filterNot { it.id == path.substringAfterLast('/') }
                respond("", HttpStatusCode.NoContent)
            }

            request.method == HttpMethod.Put && path == "$API_V1/containers/layout" -> {
                val body = json.decodeFromString(UpdateContainerLayoutRequest.serializer(), (request.body as TextContent).text)
                layoutRequests += body
                if (holdNextLayout) {
                    holdNextLayout = false
                    layoutArrived.complete(Unit)
                    releaseLayout.await()
                }
                layoutFailure?.let { return respond("", it) }
                if (garbleLayoutResponse) return respond("not json", HttpStatusCode.OK, jsonHeaders)
                if (body.slots.filterNotNull().let { it.size != it.toSet().size }) {
                    return respond("""{"message":"A container can only sit in one spot on the shelves."}""", HttpStatusCode.BadRequest, jsonHeaders)
                }
                val current = serverContainers.sortedBy { it.createdAtEpochMillis }.map { it.id to it.sortOrder }
                if (!body.onlyIfUnarranged || ShelfLayout.isInCreationOrder(current)) {
                    val slots = ShelfLayout.assign(current, body.slots)
                    serverContainers = serverContainers.map { it.copy(sortOrder = slots.getValue(it.id)) }
                }
                containers()
            }

            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    /** The account's containers; only the list itself comes with the library's order, as on the real server (FIX-99). */
    private fun MockRequestHandleScope.containers(withLibrarySort: Boolean = false) = respond(
        json.encodeToString(ContainerListResponse.serializer(), ContainerListResponse(serverContainers, serverLibrarySort.takeIf { withLibrarySort })),
        HttpStatusCode.OK,
        jsonHeaders,
    )

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun testAPausedLayoutStaysOnScreenUnsavedUntilResumed() = runTest {
        // Given: a move made away from home, and its task paused (FEAT-52)
        val store = InMemoryKeyValueStore()
        val repo = newRepo(store)
        repo.refreshContainers()
        online = false
        repo.updateContainerSlotMap(listOf("b", "a"))
        repo.observeTasks().first().single().pause()
        online = true

        // When: the app restarts, refreshes, and another move is made
        val restarted = newRepo(store)
        restarted.refreshContainers()
        restarted.updateContainerSlotMap(listOf("b", null, "a"))

        // Then
        assertTrue(layoutRequests.isEmpty())
        assertEquals(listOf("b", null, "a"), restarted.slots())
        assertEquals(AsyncTaskStatus.PAUSED, restarted.observeTasks().first().single().summary.status)

        // When
        restarted.observeTasks().first().single().resume()
        restarted.observeTasks().first { it.isEmpty() }

        // Then: only the latest is saved
        assertEquals(listOf(UpdateContainerLayoutRequest(listOf("b", null, "a"))), layoutRequests)
    }

    @Test
    fun testAStoppedLayoutPutsTheShelvesBack() = runTest {
        // Given
        val store = InMemoryKeyValueStore()
        val repo = newRepo(store)
        repo.refreshContainers()
        online = false
        repo.updateContainerSlotMap(listOf("b", "a"))
        online = true

        // When
        repo.observeTasks().first().single().stop()
        repo.observeContainerSlotMap().first { it == listOf("a", "b") }

        // Then
        assertTrue(layoutRequests.isEmpty())
        assertEquals(emptyList(), repo.observeTasks().first())
        assertNull(store.read(LocalStoreKeys.PENDING_SHELF_LAYOUT))
    }
}
