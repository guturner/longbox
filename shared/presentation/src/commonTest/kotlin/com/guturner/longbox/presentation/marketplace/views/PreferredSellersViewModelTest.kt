package com.guturner.longbox.presentation.marketplace.views

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.SellerNames
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.presentation.common.Loadable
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PreferredSellersViewModelTest {

    private val repository = object : PreferredSellerRepository {
        var stored = listOf("tfaw", "mycomicshop")
        val saves = mutableListOf<List<String>>()
        var refuse: ApplicationError? = null
        var unreachable = false

        override suspend fun preferredSellers(): Result<List<String>> = if (unreachable) Result.Failure(ApplicationError.Offline) else Result.Success(stored)

        override suspend fun save(sellers: List<String>): Result<List<String>> {
            saves += sellers
            refuse?.let { return Result.Failure(it) }
            stored = sellers
            return Result.Success(sellers)
        }
    }

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun PreferredSellersViewModel.sellers() = (state.value.sellers as Loadable.Ready).value

    @Test
    fun testLoadsTheAccountsListInOrder() = runTest {
        assertEquals(listOf("tfaw", "mycomicshop"), PreferredSellersViewModel(repository).sellers())
    }

    @Test
    fun testAddSavesAtTheEndAndClearsTheBox() = runTest {
        // Given
        val vm = PreferredSellersViewModel(repository)

        // When
        vm.setDraft(" @midtowncomics ")
        vm.add()

        // Then
        assertEquals(listOf(listOf("tfaw", "mycomicshop", "midtowncomics")), repository.saves)
        assertEquals("", vm.state.value.draft)
    }

    @Test
    fun testInvalidOrRepeatedNamesAreExplainedNotSaved() = runTest {
        // Given
        val vm = PreferredSellersViewModel(repository)

        // When / Then
        vm.setDraft("two words")
        vm.add()
        assertNotNull(vm.state.value.message)
        vm.setDraft("TFAW")
        vm.add()
        assertEquals("TFAW is already on the list.", vm.state.value.message?.text)
        assertTrue(repository.saves.isEmpty())
    }

    @Test
    fun testDraggingReordersAndSavesOnceWhenDropped() = runTest {
        // Given
        repository.stored = listOf("a", "b", "c")
        val vm = PreferredSellersViewModel(repository)

        // When: "c" dragged up past two rows, then dropped
        vm.move(2, 1)
        vm.move(1, 0)
        vm.finishMove()

        // Then
        assertEquals(listOf("c", "a", "b"), vm.sellers())
        assertEquals(listOf(listOf("c", "a", "b")), repository.saves)
    }

    @Test
    fun testDroppingInTheSamePlaceSavesNothing() = runTest {
        // Given
        val vm = PreferredSellersViewModel(repository)

        // When
        vm.move(0, 1)
        vm.move(1, 0)
        vm.finishMove()

        // Then
        assertTrue(repository.saves.isEmpty())
    }

    @Test
    fun testRefusedSaveGoesBackToTheSavedList() = runTest {
        // Given: offline
        repository.refuse = ApplicationError.Offline
        val vm = PreferredSellersViewModel(repository)

        // When
        vm.remove("tfaw")

        // Then
        assertEquals(listOf("tfaw", "mycomicshop"), vm.sellers())
        assertNotNull(vm.state.value.message)
    }

    @Test
    fun testTypingClearsTheLastMessage() = runTest {
        // Given
        val vm = PreferredSellersViewModel(repository)
        vm.setDraft("bad name")
        vm.add()

        // When
        vm.setDraft("good")

        // Then
        assertNull(vm.state.value.message)
    }

    @Test
    fun testNothingCanBeChangedBeforeTheListIsRead() = runTest {
        // Given: the server can't be reached, so what's on the list isn't known
        repository.unreachable = true
        val vm = PreferredSellersViewModel(repository)
        vm.setDraft("midtowncomics")

        // When
        vm.add()
        vm.remove("tfaw")
        vm.move(0, 1)
        vm.finishMove()

        // Then: saving now would replace a list the user can't see
        assertIs<Loadable.Failed>(vm.state.value.sellers)
        assertEquals(emptyList(), repository.saves)
    }

    @Test
    fun testMovesThatGoNowhereAreIgnoredAndAFullListSaysSo() = runTest {
        // Given
        repository.stored = List(SellerNames.MAX_SELLERS) { "seller$it" }
        val vm = PreferredSellersViewModel(repository)

        // When
        listOf(0 to 0, -1 to 1, 0 to SellerNames.MAX_SELLERS, SellerNames.MAX_SELLERS to 0).forEach { (from, to) -> vm.move(from, to) }
        vm.setDraft("onemore")
        vm.add()

        // Then
        assertEquals(repository.stored, vm.sellers())
        assertEquals("Up to ${SellerNames.MAX_SELLERS} preferred sellers.", vm.state.value.message?.text)
        assertEquals(emptyList(), repository.saves)
    }
}
