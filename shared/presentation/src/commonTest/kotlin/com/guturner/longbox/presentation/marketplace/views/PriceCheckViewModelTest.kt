package com.guturner.longbox.presentation.marketplace.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.usecases.PriceCheckComicBookUseCase
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.marketplace.states.CoverChoice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PriceCheckViewModelTest {

    private val asked = mutableListOf<PriceCheck>()
    private var answer: Result<MarketplaceListings> = Result.Success(MarketplaceListings(emptyList(), gradeMatched = true, fetchedAtEpochMillis = 1))
    private var gate: CompletableDeferred<Unit>? = null

    private val useCase = PriceCheckComicBookUseCase(
        object : ComicBookMarketplaceRepository {
            override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> {
                asked += priceCheck
                gate?.await()
                return answer
            }

            override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> = Result.Success(null)
        },
    )

    private val links = object : ComicBookMarketplaceLinkRepository {
        override val name = "eBay"

        override fun searchLink(search: MarketplaceSearch) = "https://ebay.test/search?q=${search.keywords}"

        override fun soldListingsLink(search: MarketplaceSearch) = "https://ebay.test/sold?q=${search.keywords}"
    }

    /** Series 1 #1 (the presentation fixture), scanned as a second printing: add-on 00112. */
    private val entry = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), Fixtures.comicBook(1, Fixtures.dcComicBookPublisher))
        .copy(scannedBarcode = "76194131581200112")

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testStartsFromTheBarcodeAndAsksNothingYet() = runTest {
        // Given / When
        val vm = PriceCheckViewModel(useCase, entry, links)

        // Then
        val state = vm.state.value
        assertEquals(2, state.priceCheck.printing)
        assertEquals(CoverChoice.Lettered("A"), state.coverChoice)
        assertNull(state.listings)
        assertTrue(asked.isEmpty(), "eBay's daily budget is only spent when the user asks")
    }

    @Test
    fun testCheckSendsTheChosenDetails() = runTest {
        // Given
        val vm = PriceCheckViewModel(useCase, entry, links)
        vm.setGrade(ComicBookGrade.VERY_FINE)
        vm.setSlab(SlabPreference.RAW)

        // When
        vm.check()

        // Then
        assertEquals(PriceCheck("Series 1", "1", printing = 2, grade = ComicBookGrade.VERY_FINE, slab = SlabPreference.RAW), asked.single())
        assertEquals(Loadable.Ready(MarketplaceListings(emptyList(), gradeMatched = true, fetchedAtEpochMillis = 1)), vm.state.value.listings)
    }

    @Test
    fun testChangingTheQuestionClearsOldListings() = runTest {
        // Given
        val vm = PriceCheckViewModel(useCase, entry, links)
        vm.check()

        // When
        vm.setPrinting(1)

        // Then
        assertNull(vm.state.value.listings)
        assertEquals(1, vm.state.value.priceCheck.printing)
    }

    @Test
    fun testCoverStartsAtTheBarcodesLetter() = runTest {
        // Given: add-on 00132 is issue 1, Cover C, second printing
        val coverC = entry.copy(scannedBarcode = "76194131581200132")

        // When
        val vm = PriceCheckViewModel(useCase, coverC, links)

        // Then
        assertEquals(CoverChoice.Lettered("C"), vm.state.value.coverChoice)
        assertEquals("Cover C", vm.state.value.priceCheck.cover)
    }

    @Test
    fun testCoverPastHStartsAsANamedVariant() = runTest {
        // Given: cover 9 on the barcode, which the catalog named
        val ratio = entry.copy(scannedBarcode = "76194131581200192", ownedCoverName = "1:25 Ratio")

        // When
        val vm = PriceCheckViewModel(useCase, ratio, links)

        // Then
        assertEquals(CoverChoice.Variant, vm.state.value.coverChoice)
        assertEquals("1:25 Ratio", vm.state.value.variantName)
        assertTrue(vm.state.value.canCheck)
    }

    @Test
    fun testVariantNeedsItsNameBeforeChecking() = runTest {
        // Given
        val vm = PriceCheckViewModel(useCase, entry, links)

        // When: Variant picked, no name yet
        vm.setCoverChoice(CoverChoice.Variant)
        vm.check()

        // Then: nothing asked until the name is filled in
        assertFalse(vm.state.value.canCheck)
        assertTrue(asked.isEmpty())

        vm.setVariantName("Virgin Foil")
        vm.check()
        assertEquals("Virgin Foil", asked.single().cover)
    }

    @Test
    fun testLetteredCoverReplacesAVariantName() = runTest {
        // Given
        val vm = PriceCheckViewModel(useCase, entry, links)
        vm.setCoverChoice(CoverChoice.Variant)
        vm.setVariantName("Virgin Foil")

        // When
        vm.setCoverChoice(CoverChoice.Lettered("B"))

        // Then
        assertEquals("Cover B", vm.state.value.priceCheck.cover)
        assertTrue(vm.state.value.canCheck)
    }

    @Test
    fun testAnswerForAnOldQuestionIsDropped() = runTest {
        // Given: eBay is slow
        gate = CompletableDeferred()
        val vm = PriceCheckViewModel(useCase, entry, links)
        vm.check()

        // When: the user changes the grade before it answers
        vm.setGrade(ComicBookGrade.NEAR_MINT)
        gate?.complete(Unit)

        // Then
        assertNull(vm.state.value.listings)
    }

    @Test
    fun testFailureShowsTheServersMessage() = runTest {
        // Given
        answer = Result.Failure(ApplicationError.InvalidInput("Price Check isn't set up on the server yet."))
        val vm = PriceCheckViewModel(useCase, entry, links)

        // When
        vm.check()

        // Then
        assertEquals(Loadable.Failed(ApplicationError.InvalidInput("Price Check isn't set up on the server yet.").toUiMessage()), vm.state.value.listings)
    }

    @Test
    fun testTheMarketplaceLinksComeFromTheViewModel() = runTest {
        // Given
        val vm = PriceCheckViewModel(useCase, entry, links)

        // Then: the dialog shows the name and opens the sold listings without knowing the marketplace
        assertEquals("eBay", vm.marketplaceName)
        assertEquals(links.soldListingsLink(vm.state.value.priceCheck.search), vm.soldListingsLink())
    }

    @Test
    fun testAScanTheCatalogHasntIdentifiedCantBePriceChecked() {
        assertFailsWith<IllegalArgumentException> { PriceCheckViewModel(useCase, entry.copy(comicBook = null), links) }
    }

    @Test
    fun testANameTypedForAVariantDoesntChangeALetteredCover() = runTest {
        // Given
        val vm = PriceCheckViewModel(useCase, entry, links)
        val before = vm.state.value.priceCheck

        // When
        vm.setVariantName("1:25 Ratio")

        // Then
        assertEquals(before, vm.state.value.priceCheck)
    }
}
