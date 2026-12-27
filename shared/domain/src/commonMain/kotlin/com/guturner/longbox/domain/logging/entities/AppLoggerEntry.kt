package com.guturner.longbox.domain.logging.entities

/**
 * One line of the app's log. What happened is in [message], for people; [fields] has the same facts and more under
 * fixed names, for searching and for tools (#155), as OpenTelemetry's log records keep a body and attributes.
 */
data class AppLoggerEntry(
    val addedAtEpochMillis: Long,
    val logLevel: Char,
    val tag: String,
    val message: String,
    /** Such as `status`, `durationMs` or `requestId`. */
    val fields: Map<String, String> = emptyMap(),
    /** The request it's about, if it's about one. */
    val apiCall: LoggedApiCall? = null,
    /** Counts up from 1 as entries are added. */
    val id: Long = 0,
) {
    val levelName: String
        get() = when (logLevel) {
            'E' -> "ERROR"
            'W' -> "WARN"
            'I' -> "INFO"
            else -> "DEBUG"
        }

    /** Whether [text] is anywhere in the entry, bodies aside, in any case; blank text matches everything. */
    fun contains(text: String): Boolean {
        val wanted = text.trim()
        return wanted.isEmpty() ||
            "$levelName [$tag] $message".contains(wanted, ignoreCase = true) ||
            fields.any { (name, value) -> "$name=$value".contains(wanted, ignoreCase = true) } ||
            apiCall?.let { "${it.method} ${it.url}".contains(wanted, ignoreCase = true) } == true
    }
}
