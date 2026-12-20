package com.guturner.longbox.presentation.marketplace.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.SellerNames
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.domain.marketplace.usecases.SavePreferredSellersUseCase
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toLoadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.marketplace.states.PreferredSellersState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Settings → Marketplace (FEAT-42): the account's preferred eBay sellers in priority order. Adding, removing and
 * finishing a drag save the whole list; if the server refuses, the list goes back to what it last saved.
 */
class PreferredSellersViewModel(
    private val preferredSellerRepository: PreferredSellerRepository,
    private val savePreferredSellersUseCase: SavePreferredSellersUseCase = SavePreferredSellersUseCase(preferredSellerRepository),
) : ViewModel() {

    private val mutableState = MutableStateFlow(PreferredSellersState())
    val state: StateFlow<PreferredSellersState> = mutableState.asStateFlow()

    /** The list as the server last confirmed it, to fall back on. */
    private var saved: List<String> = emptyList()

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(sellers = Loadable.Loading, message = null) }
        viewModelScope.launch {
            val result = preferredSellerRepository.preferredSellers()
            if (result is Result.Success) saved = result.value
            mutableState.update { it.copy(sellers = result.toLoadable()) }
        }
    }

    fun setDraft(text: String) = mutableState.update { it.copy(draft = text, message = null) }

    fun add() {
        val current = current() ?: return
        val draft = mutableState.value.draft
        val name = SellerNames.normalize(draft)
        val message = when {
            name == null -> UiMessage("Use the seller's eBay username: letters, numbers, dots, dashes and underscores.")
            current.any { it.equals(name, ignoreCase = true) } -> UiMessage("$name is already on the list.")
            mutableState.value.isFull -> UiMessage("Up to ${SellerNames.MAX_SELLERS} preferred sellers.")
            else -> null
        }
        if (message != null) return mutableState.update { it.copy(message = message) }
        mutableState.update { it.copy(draft = "") }
        save(SellerNames.add(current, draft))
    }

    fun remove(seller: String) {
        val current = current() ?: return
        save(current - seller)
    }

    /** Moves a row while it's being dragged; [finishMove] saves the new order when the drag ends. */
    fun move(
        from: Int,
        to: Int,
    ) {
        val current = current() ?: return
        if (from !in current.indices || to !in current.indices || from == to) return
        val reordered = current.toMutableList().apply { add(to, removeAt(from)) }
        mutableState.update { it.copy(sellers = Loadable.Ready(reordered), message = null) }
    }

    fun finishMove() {
        val current = current() ?: return
        if (current != saved) save(current)
    }

    private fun current(): List<String>? = (mutableState.value.sellers as? Loadable.Ready)?.value

    private fun save(sellers: List<String>) {
        mutableState.update { it.copy(sellers = Loadable.Ready(sellers), message = null) }
        viewModelScope.launch {
            when (val result = savePreferredSellersUseCase(sellers)) {
                is Result.Success -> {
                    saved = result.value
                    mutableState.update { it.copy(sellers = Loadable.Ready(result.value)) }
                }

                is Result.Failure -> mutableState.update { it.copy(sellers = Loadable.Ready(saved), message = result.error.toUiMessage()) }
            }
        }
    }
}
