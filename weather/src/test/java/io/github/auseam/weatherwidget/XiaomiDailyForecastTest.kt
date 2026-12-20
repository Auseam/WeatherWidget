package io.github.auseam.weatherwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class XiaomiDailyForecastTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-11-28T02:00:00Z")

    private fun row(
        offset: Int, code: String?, time: Instant = now.minusSeconds(400), name: String? = null
    ) = XiaomiDailyRow(
        "杭州", now.toEpochMilli().toString(), offset, "26℃", "17℃", code, false,
        time.toEpochMilli().toString(), name
    )

    @Test fun usesExplicitDayOffsetsEvenWhenPublicationWasBeforeMidnight() {
        val issued = Instant.parse("2026-11-27T15:30:00Z")
        val rows = listOf(row(3, "2", issued), row(1, "0", issued), row(4, "7", issued), row(2, "1", issued))
        val parsed = XiaomiDailyForecast.parse(rows, now, zone)!!
        assertEquals(issued, parsed.updated)
        assertEquals(listOf(0, 2, 3, 95), parsed.visibleDays(now).map(ForecastDay::code))
    }

    @Test fun rejectsOldForecastEvenWithFreshRealtimeWeather() {
        assertNull(XiaomiDailyForecast.parse((1..4).map { row(it, "0", now.minusSeconds(90_000)) }, now, zone))
    }

    @Test fun rejectsMissingDayAndCityMixInsteadOfShiftingTheCards() {
        val missing = listOf(row(1, "0"), row(2, "1"), row(4, "2"), row(5, "7"))
        assertNull(XiaomiDailyForecast.parse(missing, now, zone))
        val mixed = (1..4).map { row(it, "0") }.toMutableList()
        mixed[2] = mixed[2].copy(city = "苏州")
        assertNull(XiaomiDailyForecast.parse(mixed, now, zone))
    }

    @Test fun acceptsPackedTemperaturesAndNamedConditionsWithoutFabricatingRainProbability() {
        val packed = row(1, "[0,1,99,null]").copy(
            high = "[77, 75, 73, 71]", low = "[50, 52, 54, 55]",
            fahrenheit = true, conditionName = "[晴,多云,小雨,雷阵雨]"
        )
        val parsed = XiaomiDailyForecast.parse(listOf(packed), now, zone)
        assertNotNull(parsed)
        assertEquals(listOf(0, 2, 61, 95), parsed!!.visibleDays(now).map(ForecastDay::code))
        assertEquals(25 to 10, parsed.visibleDays(now).first().temperatures)
        assertNull(parsed.visibleDays(now).last().rain)
    }
}
