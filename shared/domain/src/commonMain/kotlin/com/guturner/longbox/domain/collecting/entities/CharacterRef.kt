package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.common.CharacterId

/** A character who appears in an issue (FEAT-49): just enough to name it and find the other comics it's in. */
data class CharacterRef(
    val id: CharacterId,
    val name: String,
)
