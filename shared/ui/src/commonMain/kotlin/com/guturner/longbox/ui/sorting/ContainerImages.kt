package com.guturner.longbox.ui.sorting

import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.container_longbox_000
import longbox.shared.ui.generated.resources.container_longbox_005
import longbox.shared.ui.generated.resources.container_longbox_010
import longbox.shared.ui.generated.resources.container_longbox_015
import longbox.shared.ui.generated.resources.container_longbox_020
import longbox.shared.ui.generated.resources.container_longbox_025
import longbox.shared.ui.generated.resources.container_longbox_030
import longbox.shared.ui.generated.resources.container_longbox_035
import longbox.shared.ui.generated.resources.container_longbox_040
import longbox.shared.ui.generated.resources.container_longbox_045
import longbox.shared.ui.generated.resources.container_longbox_050
import longbox.shared.ui.generated.resources.container_longbox_055
import longbox.shared.ui.generated.resources.container_longbox_060
import longbox.shared.ui.generated.resources.container_longbox_065
import longbox.shared.ui.generated.resources.container_longbox_070
import longbox.shared.ui.generated.resources.container_longbox_075
import longbox.shared.ui.generated.resources.container_longbox_080
import longbox.shared.ui.generated.resources.container_longbox_085
import longbox.shared.ui.generated.resources.container_longbox_090
import longbox.shared.ui.generated.resources.container_longbox_095
import longbox.shared.ui.generated.resources.container_longbox_100
import longbox.shared.ui.generated.resources.container_shortbox_000
import longbox.shared.ui.generated.resources.container_shortbox_005
import longbox.shared.ui.generated.resources.container_shortbox_010
import longbox.shared.ui.generated.resources.container_shortbox_015
import longbox.shared.ui.generated.resources.container_shortbox_020
import longbox.shared.ui.generated.resources.container_shortbox_025
import longbox.shared.ui.generated.resources.container_shortbox_030
import longbox.shared.ui.generated.resources.container_shortbox_035
import longbox.shared.ui.generated.resources.container_shortbox_040
import longbox.shared.ui.generated.resources.container_shortbox_045
import longbox.shared.ui.generated.resources.container_shortbox_050
import longbox.shared.ui.generated.resources.container_shortbox_055
import longbox.shared.ui.generated.resources.container_shortbox_060
import longbox.shared.ui.generated.resources.container_shortbox_065
import longbox.shared.ui.generated.resources.container_shortbox_070
import longbox.shared.ui.generated.resources.container_shortbox_075
import longbox.shared.ui.generated.resources.container_shortbox_080
import longbox.shared.ui.generated.resources.container_shortbox_085
import longbox.shared.ui.generated.resources.container_shortbox_090
import longbox.shared.ui.generated.resources.container_shortbox_095
import longbox.shared.ui.generated.resources.container_shortbox_100
import longbox.shared.ui.generated.resources.container_stack_medium
import longbox.shared.ui.generated.resources.container_stack_short
import longbox.shared.ui.generated.resources.container_stack_tall
import org.jetbrains.compose.resources.DrawableResource

/** Each box picture shows this many percent more than the one before it (#220). */
internal const val BOX_IMAGE_STEP_PERCENT = 5

/** Short boxes from empty to full, one per [BOX_IMAGE_STEP_PERCENT]. */
internal val shortBoxImages: List<DrawableResource> = listOf(
    Res.drawable.container_shortbox_000,
    Res.drawable.container_shortbox_005,
    Res.drawable.container_shortbox_010,
    Res.drawable.container_shortbox_015,
    Res.drawable.container_shortbox_020,
    Res.drawable.container_shortbox_025,
    Res.drawable.container_shortbox_030,
    Res.drawable.container_shortbox_035,
    Res.drawable.container_shortbox_040,
    Res.drawable.container_shortbox_045,
    Res.drawable.container_shortbox_050,
    Res.drawable.container_shortbox_055,
    Res.drawable.container_shortbox_060,
    Res.drawable.container_shortbox_065,
    Res.drawable.container_shortbox_070,
    Res.drawable.container_shortbox_075,
    Res.drawable.container_shortbox_080,
    Res.drawable.container_shortbox_085,
    Res.drawable.container_shortbox_090,
    Res.drawable.container_shortbox_095,
    Res.drawable.container_shortbox_100,
)

/** Long boxes from empty to full, one per [BOX_IMAGE_STEP_PERCENT]. */
internal val longBoxImages: List<DrawableResource> = listOf(
    Res.drawable.container_longbox_000,
    Res.drawable.container_longbox_005,
    Res.drawable.container_longbox_010,
    Res.drawable.container_longbox_015,
    Res.drawable.container_longbox_020,
    Res.drawable.container_longbox_025,
    Res.drawable.container_longbox_030,
    Res.drawable.container_longbox_035,
    Res.drawable.container_longbox_040,
    Res.drawable.container_longbox_045,
    Res.drawable.container_longbox_050,
    Res.drawable.container_longbox_055,
    Res.drawable.container_longbox_060,
    Res.drawable.container_longbox_065,
    Res.drawable.container_longbox_070,
    Res.drawable.container_longbox_075,
    Res.drawable.container_longbox_080,
    Res.drawable.container_longbox_085,
    Res.drawable.container_longbox_090,
    Res.drawable.container_longbox_095,
    Res.drawable.container_longbox_100,
)

/** The picture of [container] on the shelves: a box as full as its label says, or a stack by its height. */
internal fun containerImageRes(container: Container): DrawableResource = when (container.kind) {
    ContainerKind.STACK -> when {
        container.entryCount >= 25 -> Res.drawable.container_stack_tall
        container.entryCount >= 10 -> Res.drawable.container_stack_medium
        else -> Res.drawable.container_stack_short
    }

    ContainerKind.SHORT_BOX -> shortBoxImages[boxImageStep(container)]

    ContainerKind.LONG_BOX -> longBoxImages[boxImageStep(container)]
}

/**
 * Which picture shows how full the box [container] is. Rounded down, so only a full box looks full, except that
 * a box with any comics in it never looks empty.
 */
private fun boxImageStep(container: Container): Int {
    val step = (fillPercent(container) ?: 0) / BOX_IMAGE_STEP_PERCENT
    val fewest = if (container.entryCount > 0) 1 else 0
    return step.coerceIn(fewest, 100 / BOX_IMAGE_STEP_PERCENT)
}
