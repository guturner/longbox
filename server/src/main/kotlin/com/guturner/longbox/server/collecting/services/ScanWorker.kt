package com.guturner.longbox.server.collecting.services

/** Resolves queued scans in the background; told when there's a new one so it needn't wait to poll. */
fun interface ScanWorker {
    fun wakeUp()
}
