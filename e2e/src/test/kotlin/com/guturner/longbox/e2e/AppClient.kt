package com.guturner.longbox.e2e

import com.guturner.longbox.data.collecting.repositories.LongboxApiComicBookCatalogRepository
import com.guturner.longbox.data.collecting.repositories.OfflineFirstComicBookCollectionRepository
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.marketplace.repositories.LongboxApiPreferredSellerRepository
import com.guturner.longbox.data.pulling.repositories.OfflineFirstPullListRepository
import com.guturner.longbox.data.session.repositories.LongboxApiSessionRepository
import com.guturner.longbox.data.sorting.repositories.OfflineFirstContainerRepository
import com.guturner.longbox.data.tagging.repositories.OfflineFirstUserStoryArcRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookCreatorInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope

/**
 * One device's client, built from the same data-layer pieces, the same way, as [com.guturner.longbox.ui.AppGraph]
 * builds them (ARCH-1 keeps those private to it, so screens only ever get ViewModels). The end-to-end tests drive
 * the repositories and use cases directly through this; the UI journeys use the real AppGraph, through LongboxApp.
 * When AppGraph's wiring of one of these changes, change it here too.
 */
class AppClient(
    engine: HttpClientEngine,
    baseUrl: String,
    transport: SessionTransport,
    localStore: KeyValueStore,
    appScope: CoroutineScope,
    nowMillis: () -> Long,
) {
    private val api = LongboxApiClient(engine, baseUrl, transport)
    private val offlineFirst = OfflineFirstComicBookCollectionRepository(api, localStore, appScope, nowMillis = nowMillis)
    private val comicBookCatalogRepository = LongboxApiComicBookCatalogRepository(api, offlineFirst)

    val collectionRepository: ComicBookCollectionRepository = offlineFirst
    val scanRepository: ComicBookScanRepository = offlineFirst
    val syncRepository: SyncRepository = offlineFirst
    val containerRepository: ContainerRepository = OfflineFirstContainerRepository(api, localStore, appScope, nowMillis = nowMillis)
    val sessionRepository: SessionRepository = LongboxApiSessionRepository(api, transport, localStore)
    val pullList: PullListRepository = OfflineFirstPullListRepository(api, localStore, appScope)
    val preferredSellerRepository: PreferredSellerRepository = LongboxApiPreferredSellerRepository(api)
    val userStoryArcRepository: UserStoryArcRepository = OfflineFirstUserStoryArcRepository(api, localStore, appScope)

    val queueComicBookScan = QueueComicBookScanUseCase(offlineFirst)
    val checkComicBookOwnership = CheckComicBookOwnershipUseCase(collectionRepository)
    val removeComicBookFromCollection = RemoveComicBookFromCollectionUseCase(collectionRepository)
    val lookupComicBookInCatalog = LookupComicBookInCatalogUseCase(comicBookCatalogRepository)
    val lookupComicBookCreatorInCatalog = LookupComicBookCreatorInCatalogUseCase(comicBookCatalogRepository)
}
