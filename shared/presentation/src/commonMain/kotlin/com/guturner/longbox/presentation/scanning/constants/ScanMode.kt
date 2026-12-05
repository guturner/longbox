package com.guturner.longbox.presentation.scanning.constants

enum class ScanMode {
    /** Going through boxes or the weekly pull: every scan is added. */
    ADD,

    /** In a shop: every scan is checked against the (cached) library; adding is a deliberate tap. */
    CHECK,
}
