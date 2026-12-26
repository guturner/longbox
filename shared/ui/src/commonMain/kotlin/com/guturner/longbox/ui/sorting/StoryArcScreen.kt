package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.sorting.views.StoryArcViewModel
import com.guturner.longbox.ui.components.CenteredMessage
import com.guturner.longbox.ui.components.ComicVineAttribution
import com.guturner.longbox.ui.components.MetronAttribution
import com.guturner.longbox.ui.navigation.LongboxNavigationBar
import com.guturner.longbox.ui.navigation.NavigationActions

@Composable
internal fun StoryArcScreen(
    viewModel: StoryArcViewModel,
    navigation: NavigationActions,
    onShowInLibrary: () -> Unit,
) {
    val arc by viewModel.storyArc.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            LongboxNavigationBar((arc as? Loadable.Ready)?.value?.name ?: "Event", navigation, shrinksTitle = true)
        },
    ) { padding ->
        when (val a = arc) {
            Loadable.Loading -> CenteredMessage("Loading…", Modifier.padding(padding))

            is Loadable.Failed -> CenteredMessage(a.message.text, Modifier.padding(padding))

            is Loadable.Ready -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(a.value.name, style = MaterialTheme.typography.headlineSmall)
                Text(a.value.description ?: "No description yet.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onShowInLibrary) { Text("Show my issues in this event") }
                // Credit the catalog the arc came from (FEAT-45).
                if (a.value.id.source == IntegrationId.COMICVINE) ComicVineAttribution() else MetronAttribution()
            }
        }
    }
}
