package com.guturner.longbox.domain.logging.entities

data class AppLoggerEntry(
    val addedAtEpochMillis: Long,
    val logLevel: Char,
    val tag: String,
    val message: String,
)
