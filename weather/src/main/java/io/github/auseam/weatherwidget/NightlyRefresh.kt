package io.github.auseam.weatherwidget

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

internal object NightlyRefresh {
    private val time = LocalTime.of(3, 30)

    fun lastDue(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val today = now.atZone(zone).toLocalDate()
        val due = today.atTime(time).atZone(zone).toInstant()
        return if (due <= now) due else today.minusDays(1).atTime(time).atZone(zone).toInstant()
    }

    fun nextDue(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val date = lastDue(now, zone).atZone(zone).toLocalDate().plusDays(1)
        return date.atTime(time).atZone(zone).toInstant()
    }
}
