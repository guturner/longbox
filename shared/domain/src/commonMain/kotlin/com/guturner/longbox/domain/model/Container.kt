package com.guturner.longbox.domain.model

data class ContainerId(val value: String)

enum class ContainerKind { STACK, SHORT_BOX, LONG_BOX }

enum class ContainerLogoSlug { DC, MARVEL, BATMAN, CONAN, DYNAMITE, TITAN_BOOKS }

enum class LabelTextPosition { NONE, ABOVE, BELOW }

data class ContainerLabel(
    val logoSlug: ContainerLogoSlug,
    /** Max 10 characters. Empty when textPosition == NONE. */
    val text: String = "",
    val textPosition: LabelTextPosition = LabelTextPosition.NONE,
    val showInQr: Boolean = true,
)

data class Container(
    val id: ContainerId,
    val name: String,
    val kind: ContainerKind,
    val entryCount: Int,
    val createdAtEpochMillis: Long,
    val label: ContainerLabel? = null,
    val sortOrder: Int = 0,
)
