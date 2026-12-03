package com.guturner.longbox.domain.crediting.entities

import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.common.ComicBookCreatorId

data class ComicBookCreator(
    val id: ComicBookCreatorId,
    val name: String,
    val bio: String?,
    val imageUrl: String?,
    val birthDate: CalendarDate?,
    val deathDate: CalendarDate?
)

data class ComicBookCreatorRef(
    val id: ComicBookCreatorId,
    val name: String
)

data class ComicBookCreatorCredit(
    val comicBookCreator: ComicBookCreatorRef,
    val roles: Set<ComicBookCreatorRole>
)
