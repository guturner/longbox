package com.guturner.longbox.ui.session

/** The server this device uses, and how to pick another (FIX-103). */
data class ServerChoice(
    val address: String,
    val onChange: () -> Unit,
)
