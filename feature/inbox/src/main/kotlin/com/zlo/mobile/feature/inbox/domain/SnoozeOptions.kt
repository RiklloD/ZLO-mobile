package com.zlo.mobile.feature.inbox.domain

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

enum class SnoozeOption(val label: String) {
    ONE_HOUR("1 hour"),
    LATER_TODAY("Later today"),
    TOMORROW_MORNING("Tomorrow, 9 AM"),
}

object SnoozeTimes {
    /** Wake time in epoch millis for [option], computed from [nowMillis] in [zone]. */
    fun wakeAt(option: SnoozeOption, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        when (option) {
            SnoozeOption.ONE_HOUR -> nowMillis + 60L * 60L * 1000L
            SnoozeOption.LATER_TODAY -> nowMillis + 4L * 60L * 60L * 1000L
            SnoozeOption.TOMORROW_MORNING -> Instant.ofEpochMilli(nowMillis)
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
                .atTime(LocalTime.of(9, 0))
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        }
}
