package com.guturner.longbox.presentation.scanning.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.results.ComicBookOwnership
import com.guturner.longbox.domain.scanning.usecases.CheckComicBookOwnershipUseCase
import com.guturner.longbox.domain.scanning.usecases.QueueComicBookScanUseCase
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBookToContainerUseCase
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.scanning.constants.ScanMode
import com.guturner.longbox.presentation.scanning.states.DuplicateScan
import com.guturner.longbox.presentation.scanning.states.OwnershipCard
import com.guturner.longbox.presentation.scanning.states.ScanFeedback
import com.guturner.longbox.presentation.scanning.states.ScanState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Turns camera detections into collection entries (ADD) or ownership answers (CHECK).
 * Cameras report the same barcode many times per second, so a code is ignored if it was
 * handled within the last [REPEAT_WINDOW_MS]. Both modes work offline.
 *
 * In ADD mode, each successful scan is queued with the [ScanState.selectedContainerId] so the
 * entry lands in that container as soon as the server confirms the scan. The user can change the
 * target via [selectContainer]. A full box takes no more comics: the scan is refused with a warning
 * rather than queued (FIX-72).
 *
 * @param initialContainerId Pre-select this container when the view model is created (e.g. the
 * container the user was browsing when they tapped "Scan"). Falls back to the oldest Stack if null
 * or not found.
 */
class ScanViewModel(
    private val queueComicBookScanUseCase: QueueComicBookScanUseCase,
    private val checkOwnershipUseCase: CheckComicBookOwnershipUseCase,
    private val nowMillis: () -> Long,
    initialMode: ScanMode = ScanMode.ADD,
    private val containerRepository: ContainerRepository,
    private val initialContainerId: ContainerId? = null,
    private val checkContainerRoomUseCase: CheckContainerRoomUseCase,
    /** Changes go through use cases; [containerRepository] is only read. */
    private val moveComicBookToContainerUseCase: MoveComicBookToContainerUseCase = MoveComicBookToContainerUseCase(containerRepository),
) : ViewModel() {

    private val mutableState = MutableStateFlow(ScanState(mode = initialMode))
    val state: StateFlow<ScanState> = mutableState.asStateFlow()

    private val lastHandled = mutableMapOf<String, Long>()
    private var inFlight: String? = null

    /** Codes successfully processed in this scanner session; silently rejected if scanned again. */
    private val sessionCodes = mutableSetOf<String>()

    /**
     * Set once the user picks a target, including "no container". Until then the target is chosen
     * automatically as containers load; after it, container refreshes never override the choice.
     */
    private var userChoseContainer = false

    init {
        viewModelScope.launch {
            containerRepository.observeContainers().collect { all ->
                mutableState.update { current ->
                    // On first load: prefer initialContainerId (from navigation), then oldest Stack.
                    val resolved = if (userChoseContainer || current.selectedContainerId != null) {
                        current.selectedContainerId
                    } else {
                        val preferred = initialContainerId?.takeIf { id -> all.any { it.id == id } }
                        preferred ?: all.filter { it.kind == ContainerKind.STACK }
                            .minByOrNull { it.createdAtEpochMillis }?.id
                    }
                    current.copy(containers = all, selectedContainerId = resolved)
                }
            }
        }
    }

    fun setMode(mode: ScanMode) = mutableState.update { it.copy(mode = mode, ownership = null) }

    fun selectContainer(id: ContainerId?) {
        userChoseContainer = true
        mutableState.update { it.copy(selectedContainerId = id) }
    }

    /** Returns true if the detection was accepted (the UI uses this to vibrate / beep). */
    fun onDetected(
        mainCode: String,
        addOn: String?,
    ): Boolean {
        val key = mainCode + (addOn ?: "")
        // Session de-dup: in ADD mode, block re-scanning a code that was already successfully
        // added this session (prevents duplicate pending entries while offline). CHECK mode
        // always re-queries so the user can confirm ownership after adding.
        if (mutableState.value.mode == ScanMode.ADD && key in sessionCodes) return false
        val now = nowMillis()
        val last = lastHandled[key]
        if (inFlight == key || (last != null && now - last < REPEAT_WINDOW_MS)) return false
        inFlight = key
        lastHandled[key] = now

        viewModelScope.launch {
            when (mutableState.value.mode) {
                ScanMode.ADD -> add(key, mainCode, addOn)
                ScanMode.CHECK -> check(key, mainCode, addOn)
            }
            inFlight = null
        }
        return true
    }

    /** "I'm buying it": add the comic from the last CHECK result. Queued if away from home. */
    fun addCheckedComic() {
        val barcode = mutableState.value.ownership?.barcode ?: return
        viewModelScope.launch {
            val refused = add(barcode.fullBarcode, barcode.upc, barcode.addOn)
            mutableState.update {
                it.copy(
                    ownership = if (refused == null) {
                        it.ownership?.copy(title = "Added to your library", owned = true, barcode = null)
                    } else {
                        // Kept, so they can pick another container and try again.
                        it.ownership?.copy(title = "Not added", detail = refused.text)
                    },
                )
            }
        }
    }

    fun confirmAddCopy() {
        val pending = mutableState.value.duplicatePending ?: return
        mutableState.update { it.copy(duplicatePending = null) }
        viewModelScope.launch {
            val key = pending.mainCode + (pending.addOn ?: "")
            val containerId = mutableState.value.selectedContainerId
            val feedback = when (val result = queueComicBookScanUseCase(pending.mainCode, pending.addOn, containerId)) {
                is Result.Success -> {
                    sessionCodes.add(key)
                    mutableState.update { it.copy(sessionCount = it.sessionCount + 1) }
                    val where = if (result.value.isQueuedOnDevice) "saved on this device until you're home" else "looking it up…"
                    ScanFeedback(key, UiMessage("Added another copy — $where", isError = false))
                }

                is Result.Failure -> ScanFeedback(key, result.error.toUiMessage())
            }
            addFeedback(feedback)
        }
    }

    fun dismissDuplicate() = mutableState.update { it.copy(duplicatePending = null) }

    fun confirmMoveToContainer() {
        val pending = mutableState.value.duplicatePending ?: return
        val entryId = pending.moveComicBookCollectionEntryId ?: return
        val containerId = mutableState.value.selectedContainerId ?: return
        val key = pending.mainCode + (pending.addOn ?: "")
        mutableState.update { it.copy(duplicatePending = null) }
        viewModelScope.launch {
            val room = checkContainerRoomUseCase(containerId, movingEntryIds = listOf(entryId))
            if (room is ContainerRoom.Full) {
                addFeedback(ScanFeedback(key, room.toUiMessage()))
                return@launch
            }
            mutableState.update { it.copy(sessionCount = it.sessionCount + 1) }
            val moved = moveComicBookToContainerUseCase(entryId, containerId)
            if (moved is Result.Failure) addFeedback(ScanFeedback(key, moved.error.toUiMessage()))
        }
    }

    /** Adds the comic, or asks about a duplicate; returns why it wasn't added, or null. */
    private suspend fun add(
        key: String,
        mainCode: String,
        addOn: String?,
    ): UiMessage? {
        val containerId = mutableState.value.selectedContainerId
        println("LONGBOX-SCAN add: code=$key container=${containerId?.value}")
        val ownership = checkOwnershipUseCase(mainCode, addOn)
        println("LONGBOX-SCAN ownership: ${ownership::class.simpleName}")
        if (ownership is ComicBookOwnership.Owned) {
            val comic = ownership.copies.firstNotNullOfOrNull { it.comicBook }
            val copyCount = ownership.copies.firstOrNull()?.copyCount ?: 1
            // If we're scanning into a container, offer to move an unorganised copy instead of adding another.
            val movable = containerId?.let { ownership.copies.firstOrNull { e -> e.containerId != containerId } }
            val containerName = movable?.let { mutableState.value.containers.find { c -> c.id == containerId }?.name }
            println("LONGBOX-SCAN duplicate: movable=${movable?.id?.value} targetContainer=${containerId?.value}")
            mutableState.update {
                it.copy(
                    duplicatePending = DuplicateScan(
                        displayTitle = comic?.displayTitle ?: formatCode(key),
                        copyCount = copyCount,
                        mainCode = mainCode,
                        addOn = addOn,
                        moveComicBookCollectionEntryId = movable?.id,
                        moveContainerName = containerName,
                    ),
                )
            }
            return null
        }
        if (containerId != null) {
            val room = checkContainerRoomUseCase(containerId, newComics = 1)
            if (room is ContainerRoom.Full) {
                // Not added: the camera's repeat window keeps the warning from flooding while it's in view.
                val refused = room.toUiMessage()
                addFeedback(ScanFeedback(key, refused))
                return refused
            }
        }
        val feedback = when (val result = queueComicBookScanUseCase(mainCode, addOn, containerId)) {
            is Result.Success -> {
                sessionCodes.add(key)
                mutableState.update { it.copy(sessionCount = it.sessionCount + 1) }
                val where = if (result.value.isQueuedOnDevice) "saved on this device until you're home" else "looking it up…"
                ScanFeedback(key, UiMessage("Added ${formatCode(key)} — $where", isError = false))
            }

            is Result.Failure -> {
                lastHandled.remove(key) // let the user retry immediately
                ScanFeedback(key, result.error.toUiMessage())
            }
        }
        addFeedback(feedback)
        return feedback.message.takeIf { it.isError }
    }

    private fun addFeedback(feedback: ScanFeedback) = mutableState.update { it.copy(recent = (listOf(feedback) + it.recent).take(MAX_RECENT)) }

    private suspend fun check(
        key: String,
        mainCode: String,
        addOn: String?,
    ) {
        val card = when (val result = checkOwnershipUseCase(mainCode, addOn)) {
            is ComicBookOwnership.Owned -> {
                val comic = result.copies.firstNotNullOfOrNull { it.comicBook }
                OwnershipCard(
                    title = "You own this",
                    detail = (comic?.displayTitle ?: formatCode(key)) +
                        if ((
                                result.copies.firstOrNull()?.copyCount
                                    ?: 1
                                ) > 1
                        ) {
                            " · ${result.copies.first().copyCount} copies"
                        } else {
                            ""
                        },
                    owned = true,
                    barcode = null,
                )
            }

            is ComicBookOwnership.OwnIssueDifferentCover -> {
                val comic = result.copies.firstNotNullOfOrNull { it.comicBook }
                val issue = comic?.displayTitle ?: "issue #${result.barcode.issueNumberHint}"
                OwnershipCard(
                    title = "You own a different cover",
                    detail = "You have $issue, but not this cover/printing " +
                        "(cover ${result.barcode.coverVariant}, printing ${result.barcode.printing}).",
                    owned = false,
                    barcode = result.barcode,
                )
            }

            is ComicBookOwnership.SamePeriodicalCode -> {
                val titles = result.copies.mapNotNull { it.comicBook?.displayTitle }.distinct().ifEmpty { listOf(formatCode(key)) }
                OwnershipCard(
                    title = "You may own this",
                    detail = "You have ${titles.joinToString(", ")} with this barcode. Newsstand barcodes repeat every year, " +
                        "so check the cover date.",
                    owned = false,
                    barcode = result.barcode,
                )
            }

            is ComicBookOwnership.NotOwned -> OwnershipCard(
                title = "Not in your library",
                detail = result.barcode.issueNumberHint?.let { "Issue #$it · cover ${result.barcode.coverVariant}" } ?: formatCode(key),
                owned = false,
                barcode = result.barcode,
            )

            is ComicBookOwnership.Invalid -> {
                lastHandled.remove(key)
                OwnershipCard("Couldn't read that", result.error.message, owned = false, barcode = null)
            }
        }
        mutableState.update { it.copy(ownership = card) }
    }

    /** The main code and its add-on, 5 digits or 2 (FIX-101), set apart as printed. */
    private fun formatCode(code: String) = if (code.length == 17 || code.length == 14) "${code.take(12)} ${code.drop(12)}" else code

    private companion object {
        const val REPEAT_WINDOW_MS = 4_000L
        const val MAX_RECENT = 20
    }
}
