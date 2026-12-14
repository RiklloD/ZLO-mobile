package com.zlo.mobile.feature.inbox.domain

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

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

    /** "Wakes today 18:00", "Wakes tomorrow 09:00", "Wakes Mon 09:00", then "Wakes 3 Jan 09:00". */
    fun wakeLabel(
        untilMillis: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val until = Instant.ofEpochMilli(untilMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val time = until.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        val day = when (val days = ChronoUnit.DAYS.between(today, until.toLocalDate())) {
            0L -> "today"
            1L -> "tomorrow"
            in 2L..6L -> until.format(DateTimeFormatter.ofPattern("EEE", locale))
            else -> until.format(DateTimeFormatter.ofPattern("d MMM", locale)).also { if (days < 0) return "Waking now" }
        }
        return "Wakes $day $time"
    }
}
