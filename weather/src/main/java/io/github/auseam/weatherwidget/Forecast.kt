package io.github.auseam.weatherwidget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

internal data class City(
    val id: Long,
    val label: String,
    val latitude: Double,
    val longitude: Double
)

internal data class ForecastDay(
    val date: LocalDate,
    val code: Int?,
    val high: Double?,
    val low: Double?,
    val rain: Int?,
    val conditionLabel: String? = null
) {
    val temperatures: Pair<Int, Int>?
        get() = if (high != null && low != null) high.roundToInt() to low.roundToInt() else null
}

internal data class Forecast(val zone: ZoneId, val days: List<ForecastDay>) {
    fun visibleDays(now: Instant): List<ForecastDay> {
        val today = now.atZone(zone).toLocalDate()
        val byDate = days.associateBy(ForecastDay::date)
        return (0L until 4).map { byDate[today.plusDays(it)] ?: return emptyList() }
    }
}

internal data class Snapshot(val forecast: Forecast, val updated: Instant, val xiaomiCity: String? = null,
    val cmaStation: String? = null
) {
    fun visibleDays(now: Instant): List<ForecastDay> {
        val hours = if (cmaStation == null) 24L else 48L
        if (updated.isBefore(now.minusSeconds(hours * 3600))) return emptyList()
        val days = forecast.visibleDays(now)
        if (cmaStation != null && days.any { it.conditionLabel.isNullOrBlank() ||
                it.high == null || it.low == null || it.high < it.low }) return emptyList()
        return days
    }
}
