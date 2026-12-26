package com.guturner.longbox.e2e.journeys

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.e2e.AppClient
import com.guturner.longbox.e2e.Longbox
import com.guturner.longbox.e2e.eventually
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.assertIs

/** An account as a journey finds it: made beforehand on another device, the phone. */
class Seeded(
    val phone: AppClient,
    val boxes: Map<String, Container>,
    val comics: Map<String, ComicBookCollectionEntry>,
)

/**
 * Before a journey: on the phone, scans each comic in [scans] (series to barcode) and makes each box in [boxes], putting
 * the comics named in [boxed] in the box named with them, and waits for the server to have looked every scan up.
 */
fun Longbox.seed(
    scans: Map<String, String> = mapOf(
        "Absolute Batman #1" to Longbox.ABSOLUTE_BATMAN_UPC + "00111",
        "Absolute Batman #2" to Longbox.ABSOLUTE_BATMAN_UPC + "00211",
        "Batman #1" to Longbox.BATMAN_UPC + "00111",
    ),
    boxes: Map<String, ContainerKind> = mapOf("1.1 - Court of Owls" to ContainerKind.SHORT_BOX, "Long Box 1" to ContainerKind.LONG_BOX),
    boxed: Map<String, String> = mapOf("Batman #1" to "1.1 - Court of Owls"),
): Seeded = runBlocking {
    val phone = device()
    scans.values.forEach { code -> assertIs<Result.Success<*>>(phone.queueComicBookScan(code.take(12), code.drop(12))) }
    val made = boxes.mapValues { (name, kind) -> assertIs<Result.Success<Container>>(phone.containerRepository.createContainer(name, kind)).value }
    val entries = eventually {
        phone.collectionRepository.refreshComicBookCollection()
        phone.collectionRepository.observeComicBookCollectionEntries().first()
            .takeIf { entries ->
                entries.size == scans.size && entries.none { it.isQueuedOnDevice || it.state == ComicBookCollectionEntryLifecycleState.PENDING }
            }
    }
    val comics = scans.keys.mapNotNull { name ->
        val (series, number) = name.split(" #")
        entries.firstOrNull { it.comicBook?.series?.name == series && it.comicBook?.issueNumber?.raw == number }?.let { name to it }
    }.toMap()
    boxed.forEach { (comic, box) ->
        assertIs<Result.Success<*>>(phone.containerRepository.moveComicBookCollectionEntryToContainer(comics.getValue(comic).id, made.getValue(box).id))
    }
    Seeded(phone, made, comics)
}
