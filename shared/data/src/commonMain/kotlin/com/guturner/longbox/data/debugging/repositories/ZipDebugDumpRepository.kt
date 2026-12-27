package com.guturner.longbox.data.debugging.repositories

import com.guturner.longbox.data.debugging.entities.StoredZip
import com.guturner.longbox.data.debugging.mappers.DebugDumpMapper
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.repositories.DebugDumpRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Debug dumps as a .zip of text and JSON files (#155). */
class ZipDebugDumpRepository : DebugDumpRepository {
    // An hour of bodies is a few megabytes of text, so not on the thread drawing the screen.
    override suspend fun pack(dump: DebugDump): DebugDumpArchive = withContext(Dispatchers.Default) {
        DebugDumpArchive(DebugDumpMapper.asFileName(dump), StoredZip.of(DebugDumpMapper.asFiles(dump).mapValues { it.value.encodeToByteArray() }))
    }
}
