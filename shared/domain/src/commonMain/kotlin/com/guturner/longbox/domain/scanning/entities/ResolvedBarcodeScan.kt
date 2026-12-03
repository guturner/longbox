package com.guturner.longbox.domain.scanning.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook

data class ResolvedBarcodeScan(
    val comicBook: ComicBook,
    /** Cover the physical copy has; null when it is Cover A or unknown. */
    val ownedCoverName: String?,
)
