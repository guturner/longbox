package com.guturner.longbox.ui.collecting

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import coil3.compose.AsyncImage
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.sorting.entities.BoxItem
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.components.LinkedByHandBadge
import com.guturner.longbox.ui.components.PendingCover
import com.guturner.longbox.ui.components.PendingScanStatus
import com.guturner.longbox.ui.components.coverImageLoader
import com.guturner.longbox.ui.sorting.ComicBookDividerCover
import com.guturner.longbox.ui.sorting.dividerArtwork
import com.guturner.longbox.ui.tagging.StoryArcBadges
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import kotlin.math.abs
import kotlin.math.sign

private const val PEEK_HEIGHT_DP = 56
private const val PEEK_COVER_WIDTH_DP = 44

/**
 * Immersive "flipping through a physical box" view.
 *
 * Shows a large floating cover card that the user swipes left/right to browse.
 * Adjacent pages scale down and fade to give depth. Below the pager a peek strip
 * shows the tops of all covers in order (like comics standing up in a box), with the
 * current page highlighted and the strip auto-scrolling to keep it visible.
 *
 * Long-pressing the main card triggers [onMoveEntry] (move-to-container sheet). On desktop and web, where there's no
 * swipe, the mouse wheel flips through the box one comic per notch (FIX-89).
 *
 * Dividers stand among the comics (FEAT-47). Tapping one edits it; long-pressing it, on the main card or its top in
 * the peek strip, picks it up: the box closes up behind it and an "End of box" page is added, the user browses to
 * where it goes, and it drops in front of the page showing (from the strip, on letting go).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxBrowseContent(
    /** What stands in the box, front to back: comics, and dividers between them. */
    items: List<BoxItem>,
    onOpenComic: (ComicBookId) -> Unit,
    onMoveEntry: (ComicBookCollectionEntryId) -> Unit,
    onRemove: ((ComicBookCollectionEntryId) -> Unit)? = null,
    onOpenDiagnostics: ((ComicBookCollectionEntry) -> Unit)? = null,
    pendingComicBookCollectionEntryIds: Set<ComicBookCollectionEntryId> = emptySet(),
    isSelectionMode: Boolean = false,
    selectedComicBookCollectionEntryIds: List<ComicBookCollectionEntryId> = emptyList(),
    onEnterSelection: ((ComicBookCollectionEntryId) -> Unit)? = null,
    onToggleSelection: ((ComicBookCollectionEntryId) -> Unit)? = null,
    /** Arcs on the user's list each comic is in, shown as dots on its cover (FEAT-33). */
    arcsOn: (ComicBookCollectionEntry) -> List<UserStoryArc> = { emptyList() },
    /** Opens a divider to change or remove it (FEAT-47); null leaves dividers as they are. */
    onEditDivider: ((ComicBookDivider) -> Unit)? = null,
    /** Drops a divider at a position among everything in the box (FEAT-47); null and dividers can't be picked up. */
    onMoveDivider: ((ComicBookDivider, Int) -> Unit)? = null,
    /** Told the position of the page showing, among everything in the box, for adding a divider in front of it. */
    onCurrentIndexChange: (Int) -> Unit = {},
    /** Whether a divider is being carried, so the screen can clear the way to Drop here (FEAT-53). */
    onCarryingChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // The divider picked up, if any: the box closes up behind it, with a last page to drop it at the end.
    var carrying by remember { mutableStateOf<ComicBookDivider?>(null) }
    val carried = carrying
    val pages: List<BoxPage> = remember(items, carried) {
        if (carried == null) {
            items.map { BoxPage.of(it) }
        } else {
            items.filterNot { it is BoxItem.Divider && it.divider.id == carried.id }.map { BoxPage.of(it) } + BoxPage.End
        }
    }
    if (pages.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val current = pagerState.currentPage
    // The gesture loop below starts once; these keep it reading what's on screen now.
    val latestPages by rememberUpdatedState(pages)
    val canPickUp by rememberUpdatedState(onMoveDivider != null && !isSelectionMode)
    val moveDivider by rememberUpdatedState(onMoveDivider)

    LaunchedEffect(carried != null) { onCarryingChange(carried != null) }
    LaunchedEffect(current, carried) {
        if (carried == null) onCurrentIndexChange(current)
    }

    /** Drops the divider being carried in front of the page showing (or at the end), and puts the box back. */
    fun drop() {
        val divider = carrying ?: return
        carrying = null
        moveDivider?.invoke(divider, pagerState.currentPage)
    }
    val peekListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Fast-scroll state: long-press on the peek strip activates jog-wheel scrolling.
    var fastScroll by remember { mutableStateOf(false) }
    // Finger X position on the peek strip, written by the gesture loop, read by the velocity loop.
    val fingerXRef = remember { floatArrayOf(0f) }
    var peekRowWidth by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val peekScaleState: State<Float> = animateFloatAsState(
        targetValue = if (fastScroll) 1.5f else 1f,
        label = "peek-fast-scroll",
    )

    // Keep the active thumbnail centred in the peek strip.
    // animateScrollToItem only brings the item to the viewport's leading edge, so we use
    // animateScrollBy to scroll exactly to current * itemStep (which centres the item when
    // combined with the equal leading/trailing peekCenterPadding).
    LaunchedEffect(current, peekRowWidth) {
        if (peekRowWidth <= 0) return@LaunchedEffect
        val itemStep = with(density) { (PEEK_COVER_WIDTH_DP.dp + 4.dp).toPx() }
        val targetScroll = current.coerceAtLeast(0) * itemStep
        val currentScroll = peekListState.firstVisibleItemIndex.toFloat() * itemStep +
            peekListState.firstVisibleItemScrollOffset.toFloat()
        val delta = targetScroll - currentScroll
        if (kotlin.math.abs(delta) > 0.5f) peekListState.animateScrollBy(delta)
    }

    Column(
        modifier.fillMaxSize().boxWheelPaging { step ->
            // From the page it's heading to, so quick notches add up instead of landing on the same page.
            val target = (pagerState.targetPage + step).coerceIn(0, latestPages.lastIndex)
            scope.launch { pagerState.animateScrollToPage(target) }
        },
    ) {
        // ── Main pager ─────────────────────────────────────────────────────────
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
            pageSpacing = 16.dp,
            beyondViewportPageCount = 2,
        ) { page ->
            // Distance of this page from the current viewport center [0, 1].
            val offset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, 1f)
            val scale = 1f - 0.08f * offset
            val alpha = 1f - 0.35f * offset
            val depth = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            val entry = when (val shown = pages[page]) {
                is BoxPage.Comic -> shown.entry

                is BoxPage.Divider -> {
                    DividerPage(
                        divider = shown.divider,
                        onClick = { if (!isSelectionMode) onEditDivider?.invoke(shown.divider) },
                        onLongClick = { if (canPickUp) carrying = shown.divider },
                        modifier = depth,
                    )
                    return@HorizontalPager
                }

                BoxPage.End -> {
                    EndOfBoxPage(depth)
                    return@HorizontalPager
                }
            }
            val colorKey = entry.id.value.hashCode()
            val isPendingMove = entry.id in pendingComicBookCollectionEntryIds

            Card(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = if (isPendingMove) alpha * 0.6f else alpha
                        if (isPendingMove) {
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                        }
                    }
                    .combinedClickable(
                        onClick = {
                            if (isSelectionMode) {
                                onToggleSelection?.invoke(entry.id)
                            } else {
                                val comic = entry.comicBook
                                if (comic != null) {
                                    onOpenComic(comic.id)
                                } else if (!entry.isQueuedOnDevice) {
                                    onOpenDiagnostics?.invoke(entry)
                                }
                            }
                        },
                        onLongClick = {
                            if (isSelectionMode) {
                                onToggleSelection?.invoke(entry.id)
                            } else {
                                onEnterSelection?.invoke(entry.id) ?: onMoveEntry(entry.id)
                            }
                        },
                    ),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
            ) {
                Box(Modifier.fillMaxSize()) {
                    val comic = entry.comicBook
                    when {
                        comic != null -> {
                            val platform = LocalPlatform.current
                            AsyncImage(
                                model = comic.coverA.imageUrl?.let { platform.imageUrl(it) },
                                contentDescription = comic.displayTitle,
                                imageLoader = coverImageLoader(),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            // Title overlay at bottom
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .background(Color.Black.copy(alpha = 0.5f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    comic.displayTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            StoryArcBadges(arcsOn(entry), Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 44.dp))
                            if (entry.isLinkedByHand) LinkedByHandBadge(Modifier.align(Alignment.TopStart).padding(12.dp))
                        }

                        else -> {
                            val status = PendingScanStatus.of(entry) ?: PendingScanStatus.PROCESSING
                            PendingCover(status, entry.scannedBarcode.takeIf { status == PendingScanStatus.SAVED_OFFLINE }, colorKey)
                        }
                    }
                    if (!isSelectionMode && entry.comicBook == null) {
                        onRemove?.let { remove ->
                            TextButton(
                                onClick = { remove(entry.id) },
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                            ) { Text("Remove") }
                        }
                    }
                    if (isSelectionMode) {
                        val selIdx = selectedComicBookCollectionEntryIds.indexOf(entry.id)
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selIdx >= 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.7f)
                                    },
                                )
                                .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selIdx >= 0) {
                                Text(
                                    "${selIdx + 1}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Page counter, or where the divider being carried goes ──────────────
        if (carried != null) {
            CarryBar(
                divider = carried,
                atEnd = pages.getOrNull(current) == BoxPage.End,
                onCancel = { carrying = null },
                onDrop = ::drop,
            )
        }
        Text(
            "${current + 1} of ${pages.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(vertical = 4.dp),
        )

        // ── Peek strip — tops of all covers, like comics standing in a box ─────
        // Long-press activates fast-scroll (3× drag speed) with the current thumbnail enlarged.
        if (pages.size > 1) {
            val peekCenterPadding = remember(peekRowWidth) {
                with(density) {
                    val halfRow = peekRowWidth / 2f
                    val halfItem = PEEK_COVER_WIDTH_DP.dp.toPx() / 2f
                    max(16.dp, (halfRow - halfItem).toDp())
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(PEEK_HEIGHT_DP.dp)
                    .padding(bottom = 8.dp)
                    .onSizeChanged { peekRowWidth = it.width }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            // Wait for a press
                            var event = awaitPointerEvent()
                            while (event.changes.none { it.pressed }) {
                                event = awaitPointerEvent()
                            }
                            val firstChange = event.changes.first { it.pressed }
                            fingerXRef[0] = firstChange.position.x
                            var prevX = firstChange.position.x
                            // Picked up here, the divider drops wherever the strip has scrolled to on letting go.
                            var pickedUpHere = false

                            // Long-press → activate jog-wheel: finger position relative to strip
                            // centre drives continuous scroll. Further from centre = faster.
                            val longPressJob = scope.launch {
                                delay(viewConfiguration.longPressTimeoutMillis)
                                // Long-pressing a divider's top picks it up as well (FEAT-47).
                                val pressed = pageAt(peekListState, firstChange.position.x)
                                val divider = (latestPages.getOrNull(pressed ?: -1) as? BoxPage.Divider)?.divider
                                if (divider != null && canPickUp && carrying == null) {
                                    carrying = divider
                                    pickedUpHere = true
                                    // The box closes up behind it: browsing starts from where it stood.
                                    pagerState.scrollToPage(checkNotNull(pressed))
                                }
                                fastScroll = true
                                while (true) {
                                    withFrameMillis { }
                                    val halfWidth = peekRowWidth / 2f
                                    if (halfWidth <= 0f) continue
                                    val offset = fingerXRef[0] - halfWidth
                                    val deadZone = halfWidth * 0.10f // 10% dead zone at centre
                                    if (abs(offset) <= deadZone) continue
                                    val normalised = ((abs(offset) - deadZone) / (halfWidth - deadZone)).coerceIn(0f, 1f)
                                    // Max velocity: 8 pages/second at the strip edge (60 fps assumed)
                                    val maxPxPerFrame = peekRowWidth.toFloat() * 8f / 60f
                                    val scrollAmount = -sign(offset) * normalised * maxPxPerFrame
                                    pagerState.scroll { scrollBy(scrollAmount) }
                                }
                            }

                            // Track pointer until released
                            while (true) {
                                event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.pressed } ?: break
                                fingerXRef[0] = change.position.x
                                val delta = change.position.x - prevX
                                prevX = change.position.x
                                // Cancel long-press if the user starts dragging before 500 ms
                                if (!fastScroll && abs(delta) > viewConfiguration.touchSlop) {
                                    longPressJob.cancel()
                                }
                                // 1× drag when not in fast-scroll mode
                                if (!fastScroll && abs(delta) > 0.5f) {
                                    scope.launch { pagerState.scroll { scrollBy(-delta) } }
                                }
                                // In fast-scroll mode scroll is driven by finger position, not delta
                            }

                            longPressJob.cancel()
                            fastScroll = false
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage)
                                if (pickedUpHere) drop()
                            }
                        }
                    },
            ) {
                LazyRow(
                    state = peekListState,
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = peekCenterPadding),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    userScrollEnabled = false,
                ) {
                    itemsIndexed(pages) { index, shown ->
                        val isCurrent = index == current
                        val platform = LocalPlatform.current
                        Box(
                            Modifier
                                .width(PEEK_COVER_WIDTH_DP.dp)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    // Animate the current thumbnail larger when fast-scrolling
                                    if (isCurrent) {
                                        val s = peekScaleState.value
                                        scaleX = s
                                        scaleY = s
                                    }
                                }
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .then(
                                    if (isCurrent) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(3.dp),
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { scope.launch { pagerState.animateScrollToPage(index) } },
                        ) {
                            when (shown) {
                                is BoxPage.Comic -> shown.entry.comicBook?.coverA?.imageUrl?.let { url ->
                                    AsyncImage(
                                        model = platform.imageUrl(url),
                                        contentDescription = null,
                                        imageLoader = coverImageLoader(),
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                // Its tab, standing up above the comics like the real thing.
                                is BoxPage.Divider -> Image(
                                    painterResource(dividerArtwork(shown.divider.color)),
                                    contentDescription = null,
                                    contentScale = ContentScale.FillWidth,
                                    alignment = Alignment.TopCenter,
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                BoxPage.End -> Text(
                                    "End",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One page of the box view: a comic, a divider, or (while a divider is carried) the end of the box (FEAT-47). */
private sealed interface BoxPage {
    data class Comic(val entry: ComicBookCollectionEntry) : BoxPage

    data class Divider(val divider: ComicBookDivider) : BoxPage

    data object End : BoxPage

    companion object {
        fun of(item: BoxItem): BoxPage = when (item) {
            is BoxItem.Comic -> Comic(item.entry)
            is BoxItem.Divider -> Divider(item.divider)
        }
    }
}

/** The index of the page whose top is under [x] in the peek strip, or null for none. */
private fun pageAt(
    peekListState: LazyListState,
    x: Float,
): Int? {
    val layout = peekListState.layoutInfo
    // Item offsets start after the strip's leading padding; viewportStartOffset is minus that padding.
    val inList = x + layout.viewportStartOffset
    return layout.visibleItemsInfo.firstOrNull { inList >= it.offset && inList < it.offset + it.size }?.index
}

/** A divider standing in the box: tap to change it, long-press to pick it up. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DividerPage(
    divider: ComicBookDivider,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ComicBookDividerCover(
        divider,
        modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
    )
}

/** The last page while a divider is carried, to drop it at the back of the box. */
@Composable
private fun EndOfBoxPage(modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text("End of box", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** While a divider is carried: what it is, where it goes, and buttons to drop it there or put it back. */
@Composable
private fun CarryBar(
    divider: ComicBookDivider,
    atEnd: Boolean,
    onCancel: () -> Unit,
    onDrop: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ComicBookDividerCover(divider, Modifier.height(48.dp).width(32.dp))
        Text(
            if (atEnd) "Drop it at the back of the box" else "Drop it in front of this one",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCancel) { Text("Cancel") }
        Button(onClick = onDrop) { Text("Drop here") }
    }
}
