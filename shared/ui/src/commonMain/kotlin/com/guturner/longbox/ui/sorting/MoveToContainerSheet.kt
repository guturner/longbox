package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveToContainerSheet(
    comicBookCollectionEntryId: ComicBookCollectionEntryId,
    containers: List<Container>,
    currentContainerId: ContainerId? = null,
    onMove: (ComicBookCollectionEntryId, ContainerId) -> Unit,
    onRemoveFromContainer: (ComicBookCollectionEntryId) -> Unit,
    onCreateAndMove: ((name: String, kind: ContainerKind) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreate by remember { mutableStateOf(false) }

    val groups = listOf(
        "Stacks" to containers.filter { it.kind == ContainerKind.STACK },
        "Short Boxes" to containers.filter { it.kind == ContainerKind.SHORT_BOX },
        "Long Boxes" to containers.filter { it.kind == ContainerKind.LONG_BOX },
    ).filter { (_, list) -> list.isNotEmpty() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            "Move to container",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        HorizontalDivider()
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            groups.forEach { (header, list) ->
                Text(
                    header.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                list.forEach { container ->
                    val isCurrent = container.id == currentContainerId
                    val capacity = containerCapacity(container.kind)
                    val isFull = capacity != null && container.entryCount >= capacity
                    val fill = capacity?.let { (container.entryCount.toFloat() / it).coerceIn(0f, 1f) }
                    ContainerPickerRow(
                        container = container,
                        isCurrent = isCurrent,
                        isFull = isFull,
                        fill = fill,
                        onClick = if (isCurrent || isFull) {
                            null
                        } else {
                            {
                                onMove(comicBookCollectionEntryId, container.id)
                                onDismiss()
                            }
                        },
                    )
                }
            }
        }
        HorizontalDivider()
        TextButton(
            onClick = {
                onRemoveFromContainer(comicBookCollectionEntryId)
                onDismiss()
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) { Text("Remove from container") }
        if (onCreateAndMove != null) {
            TextButton(
                onClick = { showCreate = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) { Text("+ Create new container") }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (showCreate && onCreateAndMove != null) {
        CreateContainerDialog(
            onCreate = { name, kind ->
                onCreateAndMove(name, kind)
                showCreate = false
                onDismiss()
            },
            onDismiss = { showCreate = false },
        )
    }
}

@Composable
private fun ContainerPickerRow(
    container: Container,
    isCurrent: Boolean,
    isFull: Boolean,
    fill: Float?,
    onClick: (() -> Unit)?,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                container.name,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
                color = if (isCurrent || isFull) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Text(
                when {
                    isCurrent -> "Current"
                    isFull -> "Full"
                    else -> "${container.entryCount}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (isFull) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        if (fill != null && fill > 0f) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { fill },
                modifier = Modifier.fillMaxWidth(),
                color = when {
                    isFull -> MaterialTheme.colorScheme.error
                    fill >= 0.8f -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                },
            )
        }
    }
    HorizontalDivider()
}

/** Maximum comic capacity; null = unlimited (STACK). */
private fun containerCapacity(kind: ContainerKind) = when (kind) {
    ContainerKind.STACK -> null
    ContainerKind.SHORT_BOX -> 100
    ContainerKind.LONG_BOX -> 250
}
