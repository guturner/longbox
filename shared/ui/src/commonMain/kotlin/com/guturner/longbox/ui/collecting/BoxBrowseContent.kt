package com.guturner.longbox.ui.collecting

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.components.PendingCover
import com.guturner.longbox.ui.components.coverImageLoader
import com.guturner.longbox.ui.tagging.StoryArcBadges
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
 * Long-pressing the main card triggers [onMoveEntry] (move-to-container sheet).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxBrowseContent(
    entries: List<ComicBookCollectionEntry>,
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
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { entries.size })
    val current = pagerState.currentPage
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

    Column(modifier.fillMaxSize()) {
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
            val entry = entries[page]
            // Distance of this page from the current viewport center [0, 1].
            val offset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, 1f)
            val scale = 1f - 0.08f * offset
            val alpha = 1f - 0.35f * offset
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
                        }

                        entry.isQueuedOnDevice -> PendingCover("Saved offline\n${entry.scannedBarcode}", colorKey)

                        entry.state == ComicBookCollectionEntryLifecycleState.PENDING -> PendingCover("Still Processing", colorKey)

                        else -> PendingCover("Still Processing", colorKey, spinning = false)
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

        // ── Page counter ───────────────────────────────────────────────────────
        Text(
            "${current + 1} of ${entries.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(vertical = 4.dp),
        )

        // ── Peek strip — tops of all covers, like comics standing in a box ─────
        // Long-press activates fast-scroll (3× drag speed) with the current thumbnail enlarged.
        if (entries.size > 1) {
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

                            // Long-press → activate jog-wheel: finger position relative to strip
                            // centre drives continuous scroll. Further from centre = faster.
                            val longPressJob = scope.launch {
                                delay(viewConfiguration.longPressTimeoutMillis)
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
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage) }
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
                    itemsIndexed(entries) { index, entry ->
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
                            entry.comicBook?.coverA?.imageUrl?.let { url ->
                                AsyncImage(
                                    model = platform.imageUrl(url),
                                    contentDescription = null,
                                    imageLoader = coverImageLoader(),
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
