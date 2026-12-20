package io.github.auseam.weatherwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ForecastTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val yesterday = LocalDate.parse("2026-11-27")
    private val today = yesterday.plusDays(1)
    private val days = (0L..5).map { ForecastDay(yesterday.plusDays(it), 3, -3.4, -10.7, 40) }
    private val now = Instant.parse("2026-11-27T16:01:00Z")

    @Test fun rollsForwardAtForecastCityMidnight() {
        val expectedDates = (0L..3).map(today::plusDays)
        assertEquals(expectedDates, Forecast(zone, days).visibleDays(now).map(ForecastDay::date))
    }

    @Test fun refusesToRelabelTheNextReturnedDayWhenThereIsAGap() {
        assertTrue(Forecast(zone, days.filterNot { it.date == today.plusDays(1) }).visibleDays(now).isEmpty())
    }

    @Test fun expiredSnapshotCannotBeShownAsCurrent() {
        val snapshot = Snapshot(Forecast(zone, days), now.minusSeconds(86_401))
        assertTrue(snapshot.visibleDays(now).isEmpty())
    }

    @Test fun roundsNegativeTemperaturesAndRetainsAbsentFields() {
        assertEquals(-3 to -11, days[0].temperatures)
        assertEquals(null, days[0].copy(low = null).temperatures)
    }
}
