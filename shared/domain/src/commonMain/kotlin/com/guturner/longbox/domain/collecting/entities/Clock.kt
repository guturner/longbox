package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.common.CalendarDate

fun interface Clock {
    fun today(): CalendarDate
}
