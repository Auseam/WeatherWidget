package io.github.auseam.weatherwidget

import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.*

internal data class CmaReport(val stationId: String, val snapshot: Snapshot)

internal object CmaWeather {
    private const val BASE = "https://weather.cma.cn"
    private val zone = ZoneId.of("Asia/Shanghai")
    private val dayFormat = DateTimeFormatter.ofPattern("uuuu/MM/dd")
    private val issueFormat = DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm")

    fun fetch(city: City, savedStation: String?): CmaReport {
        val name = city.label.substringBefore(" · ").trim().removeSuffix("市")
        fun readStation(station: String): CmaReport? {
            if (!station.matches(Regex("[A-Za-z0-9]{4,8}"))) return null
            return try {
                val raw = WeatherHttp.get("$BASE/api/weather/view?stationid=$station")
                parse(raw, station, city, Instant.now())
            } catch (error: Exception) {
                android.util.Log.d("CmaWeather", "Station lookup failed: ${error.javaClass.simpleName}")
                null
            }
        }

        if (savedStation != null) readStation(savedStation)?.let { return it }
        val term = URLEncoder.encode(name, "UTF-8")
        val result = JSONObject(WeatherHttp.get("$BASE/api/autocomplete?q=$term"))
        require(result.getInt("code") == 0)
        val rows = result.getJSONArray("data")
        val stations = (0 until rows.length()).map { rows.getString(it).split('|') }
            .filter { it.size >= 4 && it[1].removeSuffix("市") == name && it[3] == "中国" }
            .map { it[0] }.distinct()
        for (station in stations) {
            if (station != savedStation) readStation(station)?.let { return it }
        }
        throw IllegalArgumentException("No matching domestic station with a current forecast")
    }

    internal fun parse(raw: String, station: String, city: City, now: Instant): CmaReport? {
        val root = JSONObject(raw)
        if (root.optInt("code", -1) != 0) return null
        val data = root.getJSONObject("data")
        val place = data.getJSONObject("location")
        val label = place.getString("name")
        if (place.getString("id") != station || label.removeSuffix("市") !=
            city.label.substringBefore(" · ").trim().removeSuffix("市")) return null
        val lat = place.getDouble("latitude")
        val lon = place.getDouble("longitude")
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0 ||
            hypot(lat - city.latitude, (lon - city.longitude) * cos(Math.toRadians(lat))) > 0.55) return null
        val issued = LocalDateTime.parse(data.getString("lastUpdate"), issueFormat).atZone(zone).toInstant()
        if (issued.isBefore(now.minusSeconds(24 * 3600L)) || issued.isAfter(now.plusSeconds(600))) return null
        val rows = data.getJSONArray("daily")
        val days = (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            val date = LocalDate.parse(row.getString("date"), dayFormat)
            val text = row.optString("dayText").trim().takeIf { it.matches(Regex("[一-龥]{1,12}")) }
            val high = row.optDouble("high").takeIf { it in -100.0..65.0 }
            val low = row.optDouble("low").takeIf { it in -100.0..65.0 }
            ForecastDay(date, XiaomiDailyForecast.namedWeather(text), high, low, null, text)
        }
        if (days.distinctBy { it.date }.size != days.size) return null
        val snap = Snapshot(Forecast(zone, days), issued, cmaStation = label)
        val visible = snap.visibleDays(now)
        if (visible.size != 4) return null
        return CmaReport(station, snap)
    }
}
