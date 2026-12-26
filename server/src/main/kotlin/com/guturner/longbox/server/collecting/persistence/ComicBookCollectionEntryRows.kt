package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.server.common.instant
import java.sql.ResultSet
import java.util.UUID

/** A row of the collection queries (entry, its catalog payload and its container) as a [ComicBookCollectionEntry]. */
object ComicBookCollectionEntryRows {
    fun asComicBookCollectionEntry(rs: ResultSet): ComicBookCollectionEntry = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(rs.getObject("id", UUID::class.java).toString()),
        scannedBarcode = rs.getString("scanned_code"),
        state = ComicBookCollectionEntryLifecycleState.valueOf(rs.getString("status")),
        comicBook = rs.getString("payload")?.let(CatalogRecords::decodeComicBook),
        ownedCoverName = rs.getString("owned_cover_name"),
        addedAtEpochMillis = rs.instant("added_at")!!.toEpochMilli(),
        copyCount = rs.getInt("copy_count"),
        containerId = rs.getString("container_id")?.let { ContainerId(it) },
        containerName = rs.getString("container_name"),
        isLinkedByHand = rs.getBoolean("linked_by_hand"),
        alias = ComicBookAlias(rs.getString("title_alias"), rs.getString("issue_number_alias")),
        isLookupPaused = rs.getString("status") == "PENDING" && rs.getString("lookup_state") == "PAUSED",
    )
}
