package com.guturner.longbox.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.barcode.ComicBarcode
import com.guturner.longbox.domain.model.Container
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.ContainerKind
import com.guturner.longbox.domain.model.EntryId
import com.guturner.longbox.domain.model.Outcome
import com.guturner.longbox.domain.repository.ContainerRepository
import com.guturner.longbox.domain.usecase.CheckOwnershipUseCase
import com.guturner.longbox.domain.usecase.Ownership
import com.guturner.longbox.domain.usecase.ScanComicUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ScanMode {
    /** Going through boxes or the weekly pull: every scan is added. */
    ADD,

    /** In a shop: every scan is checked against the (cached) library; adding is a deliberate tap. */
    CHECK,
}

data class OwnershipCard(val title: String, val detail: String, val owned: Boolean, val barcode: ComicBarcode?)

data class DuplicateScan(
    val displayTitle: String,
    val copyCount: Int,
    val mainCode: String,
    val addOn: String?,
    /** When non-null, offer to move this entry into the target container instead of adding a copy. */
    val moveEntryId: EntryId? = null,
    val moveContainerName: String? = null,
)

data class ScanUiState(
    val mode: ScanMode = ScanMode.ADD,
    /** Most recent first; shown under the viewfinder so you can see the box going in. */
    val recent: List<ScanFeedback> = emptyList(),
    val sessionCount: Int = 0,
    /** Result of the last CHECK-mode scan. */
    val ownership: OwnershipCard? = null,
    val duplicatePending: DuplicateScan? = null,
    /** All available containers to pick from in ADD mode. */
    val containers: List<Container> = emptyList(),
    /** Where scanned comics will land in ADD mode; null = no container assignment. */
    val selectedContainerId: ContainerId? = null,
)

data class ScanFeedback(val code: String, val message: UiMessage)

/**
 * Turns camera detections into collection entries (ADD) or ownership answers (CHECK).
 * Cameras report the same barcode many times per second, so a code is ignored if it was
 * handled within the last [REPEAT_WINDOW_MS]. Both modes work offline.
 *
 * In ADD mode, each successful scan is queued with the [ScanUiState.selectedContainerId] so the
 * entry lands in that container as soon as the server confirms the scan. The user can change the
 * target via [selectContainer].
 *
 * @param initialContainerId Pre-select this container when the view model is created (e.g. the
 * container the user was browsing when they tapped "Scan"). Falls back to the oldest Stack if null
 * or not found.
 */
class ScanViewModel(
    private val scanComic: ScanComicUseCase,
    private val checkOwnership: CheckOwnershipUseCase,
    private val nowMillis: () -> Long,
    initialMode: ScanMode = ScanMode.ADD,
    private val containerRepository: ContainerRepository,
    private val initialContainerId: ContainerId? = null,
) : ViewModel() {

    private val mutableState = MutableStateFlow(ScanUiState(mode = initialMode))
    val state: StateFlow<ScanUiState> = mutableState.asStateFlow()

    private val lastHandled = mutableMapOf<String, Long>()
    private var inFlight: String? = null
    /** Codes successfully processed in this scanner session; silently rejected if scanned again. */
    private val sessionCodes = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            containerRepository.observeContainers().collect { all ->
                mutableState.update { current ->
                    // On first load: prefer initialContainerId (from navigation), then oldest Stack.
                    val resolved = if (current.selectedContainerId != null) {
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

    fun selectContainer(id: ContainerId?) = mutableState.update { it.copy(selectedContainerId = id) }

    /** Returns true if the detection was accepted (the UI uses this to vibrate / beep). */
    fun onDetected(mainCode: String, addOn: String?): Boolean {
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
            add(barcode.fullCode, barcode.upc, barcode.supplement)
            mutableState.update { it.copy(ownership = it.ownership?.copy(title = "Added to your library", owned = true, barcode = null)) }
        }
    }

    fun confirmAddCopy() {
        val pending = mutableState.value.duplicatePending ?: return
        mutableState.update { it.copy(duplicatePending = null) }
        viewModelScope.launch {
            val key = pending.mainCode + (pending.addOn ?: "")
            val containerId = mutableState.value.selectedContainerId
            val feedback = when (val result = scanComic(pending.mainCode, pending.addOn, containerId)) {
                is Outcome.Success -> {
                    sessionCodes.add(key)
                    mutableState.update { it.copy(sessionCount = it.sessionCount + 1) }
                    val where = if (result.value.isQueuedOnDevice) "saved on this device until you're home" else "looking it up…"
                    ScanFeedback(key, UiMessage("Added another copy — $where", isError = false))
                }
                is Outcome.Failure -> ScanFeedback(key, result.error.toUiMessage())
            }
            mutableState.update { it.copy(recent = (listOf(feedback) + it.recent).take(MAX_RECENT)) }
        }
    }

    fun dismissDuplicate() = mutableState.update { it.copy(duplicatePending = null) }

    fun confirmMoveToContainer() {
        val pending = mutableState.value.duplicatePending ?: return
        val entryId = pending.moveEntryId ?: return
        val containerId = mutableState.value.selectedContainerId ?: return
        mutableState.update { it.copy(duplicatePending = null, sessionCount = it.sessionCount + 1) }
        viewModelScope.launch { containerRepository.moveToContainer(entryId, containerId) }
    }

    private suspend fun add(key: String, mainCode: String, addOn: String?) {
        val containerId = mutableState.value.selectedContainerId
        println("LONGBOX-SCAN add: code=$key container=${containerId?.value}")
        val ownership = checkOwnership(mainCode, addOn)
        println("LONGBOX-SCAN ownership: ${ownership::class.simpleName}")
        if (ownership is Ownership.Owned) {
            val comic = ownership.copies.firstNotNullOfOrNull { it.comic }
            val copyCount = ownership.copies.firstOrNull()?.copyCount ?: 1
            // If we're scanning into a container, offer to move an unorganised copy instead of adding another.
            val movable = containerId?.let { ownership.copies.firstOrNull { e -> e.containerId != containerId } }
            val containerName = movable?.let { mutableState.value.containers.find { c -> c.id == containerId }?.name }
            println("LONGBOX-SCAN duplicate: movable=${movable?.id?.value} targetContainer=${containerId?.value}")
            mutableState.update {
                it.copy(duplicatePending = DuplicateScan(
                    displayTitle = comic?.displayTitle ?: formatCode(key),
                    copyCount = copyCount,
                    mainCode = mainCode,
                    addOn = addOn,
                    moveEntryId = movable?.id,
                    moveContainerName = containerName,
                ))
            }
            return
        }
        val feedback = when (val result = scanComic(mainCode, addOn, containerId)) {
            is Outcome.Success -> {
                sessionCodes.add(key)
                mutableState.update { it.copy(sessionCount = it.sessionCount + 1) }
                val where = if (result.value.isQueuedOnDevice) "saved on this device until you're home" else "looking it up…"
                ScanFeedback(key, UiMessage("Added ${formatCode(key)} — $where", isError = false))
            }
            is Outcome.Failure -> {
                lastHandled.remove(key) // let the user retry immediately
                ScanFeedback(key, result.error.toUiMessage())
            }
        }
        mutableState.update { it.copy(recent = (listOf(feedback) + it.recent).take(MAX_RECENT)) }
    }

    private suspend fun check(key: String, mainCode: String, addOn: String?) {
        val card = when (val result = checkOwnership(mainCode, addOn)) {
            is Ownership.Owned -> {
                val comic = result.copies.firstNotNullOfOrNull { it.comic }
                OwnershipCard(
                    title = "You own this",
                    detail = (comic?.displayTitle ?: formatCode(key)) +
                        if ((result.copies.firstOrNull()?.copyCount ?: 1) > 1) " · ${result.copies.first().copyCount} copies" else "",
                    owned = true,
                    barcode = null,
                )
            }
            is Ownership.OwnIssueDifferentCover -> {
                val comic = result.copies.firstNotNullOfOrNull { it.comic }
                val issue = comic?.displayTitle ?: "issue #${result.barcode.issueNumberHint}"
                OwnershipCard(
                    title = "You own a different cover",
                    detail = "You have $issue, but not this cover/printing " +
                        "(cover ${result.barcode.coverVariant}, printing ${result.barcode.printing}).",
                    owned = false,
                    barcode = result.barcode,
                )
            }
            is Ownership.NotOwned -> OwnershipCard(
                title = "Not in your library",
                detail = result.barcode.issueNumberHint?.let { "Issue #$it · cover ${result.barcode.coverVariant}" } ?: formatCode(key),
                owned = false,
                barcode = result.barcode,
            )
            is Ownership.Invalid -> {
                lastHandled.remove(key)
                OwnershipCard("Couldn't read that", result.error.message, owned = false, barcode = null)
            }
        }
        mutableState.update { it.copy(ownership = card) }
    }

    private fun formatCode(code: String) =
        if (code.length == 17) "${code.take(12)} ${code.drop(12)}" else code

    private companion object {
        const val REPEAT_WINDOW_MS = 4_000L
        const val MAX_RECENT = 20
    }
}
