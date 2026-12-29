package com.guturner.longbox.presentation.session.states

import com.guturner.longbox.presentation.common.UiMessage

/** Choosing the server this device uses (FIX-103). */
data class ServerConnectionState(
    /** The address as typed so far. */
    val address: String = "",
    val isConnecting: Boolean = false,
    val message: UiMessage? = null,
    /** The address leads to a different server, and moving there forgets this one's library: ask first. */
    val asksToStartOver: Boolean = false,
    /** The server has been chosen, so there's nothing left to do here. */
    val isDone: Boolean = false,
)
