package com.guturner.longbox.presentation.marketplace.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.usecases.PriceCheckComicBookUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.marketplace.states.CoverChoice
import com.guturner.longbox.presentation.marketplace.states.PriceCheckState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Price Check on one copy (FEAT-42). The barcode fills in the printing and the cover; the user picks the
 * grade and raw or slabbed, then sees live listings. Nothing is fetched until they ask.
 */
class PriceCheckViewModel(
    private val priceCheckComicBookUseCase: PriceCheckComicBookUseCase,
    entry: ComicBookCollectionEntry,
    /** Where the links go (FEAT-42); the view shows its name and opens its sold listings. */
    private val marketplaceLinks: ComicBookMarketplaceLinkRepository,
) : ViewModel() {

    /** The marketplace's name, for the buttons ("Check eBay"). */
    val marketplaceName: String get() = marketplaceLinks.name

    /** What copies like the one being checked sold for, on the marketplace's own site. */
    fun soldListingsLink(): String = marketplaceLinks.soldListingsLink(mutableState.value.priceCheck.search)

    private val start: PriceCheck = requireNotNull(priceCheckComicBookUseCase.startingPoint(entry)) {
        "Only copies the catalog has identified can be price checked"
    }

    private val mutableState = MutableStateFlow(
        PriceCheckState(
            comicTitle = requireNotNull(entry.comicBook).displayTitle,
            priceCheck = start,
            coverChoice = coverChoiceFor(start.cover),
            variantName = start.cover?.takeIf { coverChoiceFor(it) == CoverChoice.Variant }.orEmpty(),
        ),
    )
    val state: StateFlow<PriceCheckState> = mutableState.asStateFlow()

    private var checkJob: Job? = null

    fun setPrinting(printing: Int) = change { copy(printing = printing) }

    fun setCoverChoice(choice: CoverChoice) {
        mutableState.update { it.copy(coverChoice = choice) }
        change { copy(cover = coverFor(choice, mutableState.value.variantName)) }
    }

    fun setVariantName(name: String) {
        mutableState.update { it.copy(variantName = name) }
        if (mutableState.value.coverChoice == CoverChoice.Variant) change { copy(cover = coverFor(CoverChoice.Variant, name)) }
    }

    fun setGrade(grade: ComicBookGrade?) = change { copy(grade = grade) }

    fun setSlab(slab: SlabPreference) = change { copy(slab = slab) }

    fun check() {
        if (!mutableState.value.canCheck) return
        val priceCheck = mutableState.value.priceCheck
        checkJob?.cancel()
        mutableState.update { it.copy(listings = Loadable.Loading) }
        checkJob = viewModelScope.launch {
            val result = priceCheckComicBookUseCase(priceCheck).toLoadable()
            mutableState.update { if (it.priceCheck == priceCheck) it.copy(listings = result) else it }
        }
    }

    private fun change(edit: PriceCheck.() -> PriceCheck) {
        checkJob?.cancel()
        mutableState.update { current ->
            val next = current.priceCheck.edit()
            current.copy(priceCheck = next, listings = null)
        }
    }

    private companion object {
        /** Which choice a price check's cover is: null is Cover A, "Cover B" to "Cover H" their letters, anything else a variant. */
        fun coverChoiceFor(cover: String?): CoverChoice {
            if (cover == null) return CoverChoice.Lettered(PriceCheck.COVER_LETTERS.first())
            val letter = PriceCheck.COVER_LETTERS.firstOrNull { PriceCheck.letteredCover(it) == cover }
            return letter?.let(CoverChoice::Lettered) ?: CoverChoice.Variant
        }

        fun coverFor(
            choice: CoverChoice,
            variantName: String,
        ): String? = when (choice) {
            is CoverChoice.Lettered -> PriceCheck.letteredCover(choice.letter)
            CoverChoice.Variant -> variantName.trim().ifEmpty { null }
        }
    }
}
