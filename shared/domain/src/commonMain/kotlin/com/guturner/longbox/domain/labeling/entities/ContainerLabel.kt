package com.guturner.longbox.domain.labeling.entities

import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.constants.ContainerLabelTextPosition

data class ContainerLabel(
    val logo: ContainerLabelLogo,
    /** Max 10 characters. Empty when textPosition == NONE. */
    val text: String = "",
    val textPosition: ContainerLabelTextPosition = ContainerLabelTextPosition.NONE,
    val showInQr: Boolean = true,
)
