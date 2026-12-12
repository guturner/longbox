package com.guturner.longbox.ui.marketplace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.marketplace.states.CoverChoice
import com.guturner.longbox.presentation.marketplace.views.PriceCheckViewModel
import com.guturner.longbox.ui.components.CoverImage

/**
 * Price Check (FEAT-42): printing and cover (both from the barcode when it says), grade and raw or slabbed, then the
 * marketplace's live listings for those. These are asking prices; what copies sold for is a link to the
 * marketplace's own site, since its license doesn't allow estimating a price from its data.
 */
@Composable
internal fun PriceCheckDialog(
    viewModel: PriceCheckViewModel,
    links: ComicBookMarketplaceLinkRepository,
    onDismiss: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val check = state.priceCheck

    AlertDialog(
        onDismissRequest = onDismiss,
        // Android caps a dialog's width at the platform default, which squeezed the printings onto two lines.
        // Without the cap the dialog spans the screen less a margin on phones, up to DIALOG_MAX_WIDTH elsewhere.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = DIALOG_MARGIN.dp).widthIn(max = DIALOG_MAX_WIDTH.dp).fillMaxWidth(),
        title = { Text("Price Check · ${state.comicTitle}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Printing")
                // One row sharing the width, so the five printings never wrap.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PRINTING_GAP.dp)) {
                    (1..PRINTINGS).forEach { printing ->
                        FilterChip(
                            selected = (check.printing ?: 1) == printing,
                            onClick = { viewModel.setPrinting(printing) },
                            label = { Text(ordinalLabel(printing), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Label("Cover")
                CoverPicker(state.coverChoice, onChoose = viewModel::setCoverChoice)
                if (state.coverChoice == CoverChoice.Variant) {
                    OutlinedTextField(
                        value = state.variantName,
                        onValueChange = viewModel::setVariantName,
                        singleLine = true,
                        label = { Text("Variant name") },
                        placeholder = { Text("1:25 Ratio, Virgin Foil…") },
                        isError = !state.canCheck,
                        supportingText = { Text("Required") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Label("Condition")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = check.grade == null, onClick = { viewModel.setGrade(null) }, label = { Text("Any") })
                    ComicBookGrade.entries.forEach { grade ->
                        FilterChip(
                            selected = check.grade == grade,
                            onClick = { viewModel.setGrade(grade) },
                            label = { Text(grade.abbreviation) },
                        )
                    }
                }
                check.grade?.let { grade ->
                    Text(
                        "${grade.label} (${grade.lowest}–${grade.highest})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlabPreference.entries.forEach { slab ->
                        FilterChip(selected = check.slab == slab, onClick = { viewModel.setSlab(slab) }, label = { Text(slab.label) })
                    }
                }

                HorizontalDivider()
                when (val listings = state.listings) {
                    null -> Button(onClick = viewModel::check, enabled = state.canCheck, modifier = Modifier.fillMaxWidth()) { Text("Check ${links.name}") }
                    Loadable.Loading -> Text("Asking ${links.name}…")
                    is Loadable.Failed -> Text(listings.message.text, color = MaterialTheme.colorScheme.error)
                    is Loadable.Ready -> Listings(listings.value, gradeChosen = check.grade != null, marketplace = links.name, onOpen = uriHandler::openUri)
                }
                TextButton(onClick = { uriHandler.openUri(links.soldListingsLink(check.search)) }) {
                    Text("See what it sold for on ${links.name}")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun Listings(
    listings: MarketplaceListings,
    gradeChosen: Boolean,
    marketplace: String,
    onOpen: (String) -> Unit,
) {
    Text(
        "For sale on $marketplace now: asking prices, not what copies sold for.",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (gradeChosen && !listings.gradeMatched) {
        Text(
            "Sellers didn't give grades for these, so every condition is shown.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
    if (listings.listings.isEmpty()) {
        Text("Nothing matching is for sale right now.")
        return
    }
    listings.listings.forEach { listing -> ListingRow(listing) { onOpen(listing.listingUrl) } }
}

@Composable
private fun ListingRow(
    listing: MarketplaceListing,
    onOpen: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Open listing", onClick = onOpen).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(listing.imageUrl, listing.title, Modifier.width(LISTING_THUMB_WIDTH.dp))
        Column(Modifier.weight(1f)) {
            Text(listing.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    listing.price.display,
                    listing.shipping?.let { if (it.minorUnits == 0L) "free shipping" else "+ ${it.display} shipping" },
                    buyingLabel(listing.buyingOptions),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge)

private val SlabPreference.label: String
    get() = when (this) {
        SlabPreference.RAW -> "Raw"
        SlabPreference.SLABBED -> "Slabbed"
    }

/** Cover A through H, or Variant, as a drop-down. */
@Composable
private fun CoverPicker(
    choice: CoverChoice,
    onChoose: (CoverChoice) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("${choice.label} ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CoverChoice.all.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        onChoose(option)
                    },
                )
            }
        }
    }
}

private val CoverChoice.label: String
    get() = when (this) {
        is CoverChoice.Lettered -> letter
        CoverChoice.Variant -> "Variant"
    }

private fun buyingLabel(options: Set<BuyingOption>): String? = when {
    BuyingOption.AUCTION in options -> "auction"
    BuyingOption.BEST_OFFER in options -> "or best offer"
    else -> null
}

/** 1st, 2nd, 3rd, 4th, 5th. */
internal fun ordinalLabel(n: Int): String = n.toString() + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

private const val PRINTINGS = 5
private const val LISTING_THUMB_WIDTH = 48
private const val DIALOG_MARGIN = 16
private const val DIALOG_MAX_WIDTH = 560
private const val PRINTING_GAP = 6
