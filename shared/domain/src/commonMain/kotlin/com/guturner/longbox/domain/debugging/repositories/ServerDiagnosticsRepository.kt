package com.guturner.longbox.domain.debugging.repositories

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics

/** How the server says it's doing (#155). */
interface ServerDiagnosticsRepository {
    /** Where the app looks for the server. */
    val serverUrl: String

    suspend fun findDiagnostics(): Result<ServerDiagnostics>
}
