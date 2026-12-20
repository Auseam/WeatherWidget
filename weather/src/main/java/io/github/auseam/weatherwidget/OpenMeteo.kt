package io.github.auseam.weatherwidget

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId

// Daily Open-Meteo fields and the JSON-array approach are adapted from upstream WeatherService.kt.
internal object OpenMeteo {
    fun search(term: String): List<City> {
        val name = URLEncoder.encode(term.trim().removeSuffix("市"), "UTF-8")
        val json = JSONObject(WeatherHttp.get("https://geocoding-api.open-meteo.com/v1/search?name=$name&count=10&language=zh&format=json"))
        val cities = json.optJSONArray("results") ?: return emptyList()
        return (0 until cities.length()).mapNotNull { index ->
            val row = cities.getJSONObject(index)
            val latitude = row.optDouble("latitude")
            val longitude = row.optDouble("longitude")
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || !row.has("id")) {
                return@mapNotNull null
            }
            val label = listOf("name", "admin1", "country").map { row.optString(it) }
                .filter(String::isNotBlank).distinct().joinToString(" · ")
            City(row.getLong("id"), label, latitude, longitude)
        }
    }

    fun fetch(city: City): String = WeatherHttp.get(
        "https://api.open-meteo.com/v1/forecast?latitude=${city.latitude}&longitude=${city.longitude}" +
            "&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max" +
            "&temperature_unit=celsius&timezone=auto&forecast_days=6"
    )

    fun parseForecast(body: String): Forecast {
        val root = JSONObject(body)
        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val highs = daily.getJSONArray("temperature_2m_max")
        val lows = daily.getJSONArray("temperature_2m_min")
        val rain = daily.optJSONArray("precipitation_probability_max")
        val days = (0 until dates.length()).map { i ->
            ForecastDay(
                LocalDate.parse(dates.getString(i)),
                codes.optInt(i, -1).takeIf { it >= 0 },
                highs.number(i),
                lows.number(i),
                rain?.optInt(i, -1)?.takeIf { it in 0..100 },
                daily.optJSONArray("condition_label")?.let { if (it.isNull(i)) null else it.optString(i) }
            )
        }
        return Forecast(ZoneId.of(root.getString("timezone")), days)
    }

    // Use the same dated daily schema in both caches so upgrades can still read existing forecasts.
    fun encodeDaily(forecast: Forecast): JSONObject {
        val days = forecast.days
        val daily = JSONObject()
            .put("time", JSONArray(days.map { it.date.toString() }))
            .put("weather_code", JSONArray(days.map { it.code }))
            .put("condition_label", JSONArray(days.map { it.conditionLabel }))
            .put("temperature_2m_max", JSONArray(days.map { it.high }))
            .put("temperature_2m_min", JSONArray(days.map { it.low }))
        return JSONObject().put("timezone", forecast.zone.id).put("daily", daily)
    }

    private fun JSONArray.number(index: Int): Double? = optDouble(index).takeIf(Double::isFinite)
}
