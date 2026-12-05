package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.collecting.entities.CalendarDate

data class ComicBookReleaseWeek(
    val start: CalendarDate,
    val end: CalendarDate,
) {
    companion object {
        /**
         * The Sunday-to-Saturday week containing [day]. New comics reach US stores on
         * Wednesdays, so a week labeled by its Wednesday is unambiguous.
         */
        fun containing(day: CalendarDate): ComicBookReleaseWeek {
            val daysSinceSunday = day.dayOfWeek % 7 // Sunday (7) -> 0
            val start = day.plusDays(-daysSinceSunday.toLong())
            return ComicBookReleaseWeek(start, start.plusDays(6))
        }
    }

    val wednesday: CalendarDate get() = start.plusDays(3)
    fun previous(): ComicBookReleaseWeek = containing(start.plusDays(-1))
    fun next(): ComicBookReleaseWeek = containing(end.plusDays(1))
}
