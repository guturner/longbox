package com.guturner.longbox.domain.debugging.repositories

import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive

/** Packs a debug dump into one file (#155). */
interface DebugDumpRepository {
    suspend fun pack(dump: DebugDump): DebugDumpArchive
}
