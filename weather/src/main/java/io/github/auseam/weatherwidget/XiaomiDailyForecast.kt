package io.github.auseam.weatherwidget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

internal data class XiaomiDailyRow(
    val city: String,
    val published: String?,
    val offset: Int?,
    val high: String?,
    val low: String?,
    val condition: String?,
    val fahrenheit: Boolean,
    val forecastPublished: String? = null,
    val conditionName: String? = null
)

internal object XiaomiDailyForecast {
    const val SLEET = 1000
    const val HAIL = 1001
    const val DUST = 1002
    const val HAZE = 1003

    fun parse(rows: List<XiaomiDailyRow>, now: Instant, zone: ZoneId): Snapshot? {
        val today = now.atZone(zone).toLocalDate()
        val todayRow = rows.firstOrNull { it.offset == 1 } ?: rows.firstOrNull { it.offset == null }
            ?: return null
        val city = todayRow.city.trim().takeIf(String::isNotEmpty) ?: return null
        val forecastTime = todayRow.forecastPublished?.trim()?.toLongOrNull()
        val published = (forecastTime ?: todayRow.published?.trim()?.toLongOrNull())
            ?.let(Instant::ofEpochMilli) ?: return null
        if (published.isBefore(now.minusSeconds(86_400)) || published.isAfter(now.plusSeconds(300))) return null

        // The documented per-row day index is relative to today. A packed or undated
        // result has no way to distinguish today's list from yesterday's cached list.
        val explicitDays = rows.size > 1 && rows.all { it.offset != null }
        if ((!explicitDays || forecastTime == null) && published.atZone(zone).toLocalDate() != today) return null

        val hasOffsets = rows.any { it.offset != null }
        val days = if (rows.size == 1) {
            val high = fields(todayRow.high)
            val low = fields(todayRow.low)
            val codes = fields(todayRow.condition)
            val names = fields(todayRow.conditionName)
            (0 until minOf(high.size, low.size, 5)).mapNotNull { i ->
                day(todayRow, i + 1, high[i], low[i], codes.getOrNull(i), names.getOrNull(i), today)
            }
        } else {
            rows.mapIndexedNotNull { i, row ->
                if (row.city.trim() != city || row.offset == null && hasOffsets) {
                    return@mapIndexedNotNull null
                }
                day(row, row.offset ?: i + 1, row.high, row.low, row.condition, row.conditionName, today)
            }
        }
        if (days.map(ForecastDay::date).distinct().size != days.size) return null
        val forecast = Forecast(zone, days)
        return if (forecast.visibleDays(now).size == 4) Snapshot(forecast, published, city) else null
    }

    private fun fields(raw: String?): List<String> =
        raw.orEmpty().trim().removeSurrounding("[", "]").split(',', '|', ';')

    private fun day(
        row: XiaomiDailyRow, offset: Int, high: String?, low: String?, condition: String?, name: String?,
        today: LocalDate
    ): ForecastDay? {
        if (offset !in 1..5) return null
        val highC = celsius(high, row.fahrenheit) ?: return null
        val lowC = celsius(low, row.fahrenheit) ?: return null
        if (lowC > highC) return null
        return ForecastDay(
            today.plusDays(offset.toLong() - 1), namedWeather(name) ?: weatherCode(condition), highC, lowC, null
        )
    }

    private fun celsius(raw: String?, fahrenheit: Boolean): Double? {
        val value = raw?.trim()?.trim('"')?.trim() ?: return null
        val number = value.removeSuffix("℃").removeSuffix("℉")
            .removeSuffix("°C").removeSuffix("°F").removeSuffix("°")
            .trim().replace('−', '-').toDoubleOrNull() ?: return null
        val converted = if (value.endsWith("℉") || value.endsWith("°F") ||
            fahrenheit && !value.endsWith("℃") && !value.endsWith("°C")) {
            (number - 32.0) * 5.0 / 9.0
        } else number
        return converted.takeIf { it in -100.0..65.0 }
    }

    // Xiaomi's theme documentation defines a separate code table. Normalize to the existing icons.
    private fun weatherCode(raw: String?): Int? = when (raw?.trim()?.trim('"')?.toIntOrNull()) {
        0 -> 0
        1 -> 2
        2 -> 3
        3 -> 45
        4, 5, 6, 9 -> 65
        7 -> 95
        8 -> 80
        10 -> 63
        11 -> 61
        12 -> SLEET
        13, 15 -> 75
        14, 16, 17 -> 71
        18, 19, 20, 21, 23 -> DUST
        22 -> HAIL
        24 -> HAZE
        25 -> 67
        else -> null
    }

    internal fun namedWeather(raw: String?): Int? = when (raw?.trim()?.trim('"')?.lowercase(Locale.ROOT)) {
        "晴", "晴朗", "sunny", "clear" -> 0
        "少云", "partly cloudy" -> 1
        "多云", "cloudy" -> 2
        "阴", "阴天", "overcast" -> 3
        "雾", "fog" -> 45
        "小雨", "light rain" -> 61
        "中雨", "moderate rain", "雨", "rain" -> 63
        "大雨", "暴雨", "大暴雨", "特大暴雨", "heavy rain" -> 65
        "阵雨", "showers" -> 80
        "雷阵雨", "雷雨", "雷阵雨伴有冰雹", "thunderstorm" -> 95
        "小雪", "中雪", "雪", "阵雪", "snow" -> 71
        "大雪", "暴雪" -> 75
        "浓雾", "强浓雾", "轻雾" -> 45
        "冻雨", "freezing rain" -> 67
        "雨夹雪", "sleet" -> SLEET
        "冰雹", "hail" -> HAIL
        "扬沙", "浮尘", "沙尘", "沙尘暴", "dust" -> DUST
        "霾", "haze" -> HAZE
        else -> null
    }
}
