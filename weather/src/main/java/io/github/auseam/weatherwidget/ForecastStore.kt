package io.github.auseam.weatherwidget

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.time.Instant

internal enum class Metric { TEMPERATURE, RAIN }
internal enum class OnlineProblem { NETWORK, RESPONSE }
internal enum class ForecastSource { XIAOMI, CMA, OPEN_METEO }
internal data class ForecastRequest(val source: ForecastSource, val city: City?, val autoLocate: Boolean = false) {
    val followXiaomi get() = source == ForecastSource.XIAOMI
}

internal class ForecastStore(context: Context) {
    private val prefs = context.getSharedPreferences("forecast", Context.MODE_PRIVATE)

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    var metric: Metric
        get() = if (prefs.getBoolean("rain", false)) Metric.RAIN else Metric.TEMPERATURE
        set(value) { prefs.edit().putBoolean("rain", value == Metric.RAIN).apply() }

    var openXiaomi: Boolean
        get() = prefs.getBoolean("open_xiaomi", true)
        set(value) { prefs.edit().putBoolean("open_xiaomi", value).apply() }

    var source: ForecastSource
        get() = ForecastSource.entries.find { it.name == prefs.getString("source_mode", null) }
            ?: if (prefs.getBoolean("follow_xiaomi", true)) ForecastSource.XIAOMI else ForecastSource.OPEN_METEO
        set(value) { prefs.edit().putString("source_mode", value.name).apply() }
    val followXiaomi get() = source == ForecastSource.XIAOMI

    var opacity: Int
        get() = prefs.getInt("background_opacity", 92).coerceIn(0, 100)
        set(value) { prefs.edit().putInt("background_opacity", value.coerceIn(0, 100)).apply() }

    val xiaomiStatus: XiaomiStatus?
        get() = XiaomiStatus.entries.firstOrNull { it.name == prefs.getString("xiaomi_status", null) }

    var onlineProblem: OnlineProblem?
        get() = OnlineProblem.entries.firstOrNull { it.name == prefs.getString("online_problem", null) }
        set(value) { prefs.edit().putString("online_problem", value?.name).apply() }

    var autoLocate: Boolean
        get() = prefs.getBoolean("follow_location", false)
        set(value) {
            val edit = prefs.edit().putBoolean("follow_location", value).remove("location_attempt")
                .remove("location_ok").remove("location_problem")
            // An existing manual forecast is the starting point until a new fix and forecast both succeed.
            if (value && prefs.contains("city")) edit.remove("located_city")
            edit.apply()
        }

    val locationProblem get() = prefs.getBoolean("location_problem", false)

    fun locationDue(now: Instant): Boolean {
        val due = NightlyRefresh.lastDue(now).toEpochMilli()
        val last = prefs.getLong("location_attempt", 0)
        return prefs.getLong("location_ok", 0) < due &&
            (last < due || now.toEpochMilli() - last >= 30 * 60_000L)
    }

    fun failedLocation(now: Instant) {
        prefs.edit().putLong("location_attempt", now.toEpochMilli()).putBoolean("location_problem", true).remove("location_ok").apply()
    }

    fun request() = ForecastRequest(source, selectedCity(), source == ForecastSource.CMA && autoLocate)

    fun selectedCity(): City? {
        val automatic = if (source == ForecastSource.CMA && autoLocate) prefs.getString("located_city", null) else null
        val value = automatic ?: prefs.getString("city", null) ?: return null
        val json = JSONObject(value)
        return City(json.getLong("id"), json.getString("label"), json.getDouble("lat"), json.getDouble("lon"))
    }

    fun selectCity(city: City) {
        prefs.edit().putString("city", encodeCity(city)).remove("online_problem").remove("cma_problem").apply()
    }

    private fun encodeCity(city: City) = JSONObject().put("id", city.id).put("label", city.label)
        .put("lat", city.latitude).put("lon", city.longitude).toString()

    fun snapshot(city: City): Snapshot? {
        val value = prefs.getString("snapshot", null) ?: return null
        return try {
            val json = JSONObject(value)
            if (json.getLong("city") != city.id) return null
            Snapshot(OpenMeteo.parseForecast(json.getString("forecast")), Instant.ofEpochMilli(json.getLong("updated")))
        } catch (error: Exception) {
            Log.w("ForecastStore", "Invalid cached forecast")
            null
        }
    }

    fun save(city: City, forecast: String, updated: Instant) {
        val value = JSONObject().put("city", city.id).put("forecast", forecast)
            .put("updated", updated.toEpochMilli())
        prefs.edit().putString("snapshot", value.toString()).remove("online_problem").apply()
    }

    fun xiaomiSnapshot(): Snapshot? {
        val value = prefs.getString("xiaomi_snapshot", null) ?: return null
        return try {
            val json = JSONObject(value)
            Snapshot(OpenMeteo.parseForecast(json.getJSONObject("forecast").toString()),
                Instant.ofEpochMilli(json.getLong("updated")), json.getString("label"))
        } catch (error: Exception) {
            Log.w("ForecastStore", "Invalid Xiaomi forecast cache")
            null
        }
    }

    fun recordXiaomi(result: XiaomiResult) {
        val snapshot = result.snapshot
        val raw = snapshot?.let {
            JSONObject().put("updated", it.updated.toEpochMilli()).put("label", it.xiaomiCity)
                .put("forecast", OpenMeteo.encodeDaily(it.forecast)).toString()
        }
        val edit = prefs.edit().putString("xiaomi_status", result.problem?.name)
        if (raw != null || result.problem != XiaomiStatus.EMPTY) edit.putString("xiaomi_snapshot", raw)
        edit.apply()
    }

    private fun cmaPrefix(city: City): String =
        if (source == ForecastSource.CMA && autoLocate && prefs.contains("located_city") &&
            prefs.getLong("located_cma_city", 0) == city.id) "located_cma_" else "cma_"

    fun cmaStation(city: City): String? {
        val prefix = cmaPrefix(city)
        return prefs.getString(prefix + "station", null)?.takeIf { prefs.getLong(prefix + "city", 0) == city.id }
    }

    fun cmaFetched(city: City): Instant = Instant.ofEpochMilli(prefs.getLong(cmaPrefix(city) + "fetched", 0))

    fun saveCma(city: City, report: CmaReport, fetched: Instant, located: Boolean = false) {
        val s = report.snapshot
        val prefix = if (located) "located_cma_" else cmaPrefix(city)
        val edit = prefs.edit().putLong(prefix + "city", city.id).putString(prefix + "station", report.stationId)
            .putString(prefix + "label", s.cmaStation).putLong(prefix + "issued", s.updated.toEpochMilli())
            .putString(prefix + "days", OpenMeteo.encodeDaily(s.forecast).toString())
            .putLong(prefix + "fetched", fetched.toEpochMilli()).remove("cma_problem")
        if (located) edit.putString("located_city", encodeCity(city)).putLong("location_ok", fetched.toEpochMilli())
            .putLong("location_attempt", fetched.toEpochMilli()).remove("location_problem")
        edit.apply()
    }

    var cmaProblem: Boolean
        get() = prefs.getBoolean("cma_problem", false)
        set(value) { prefs.edit().putBoolean("cma_problem", value).apply() }

    private fun cachedCma(prefix: String, now: Instant): Snapshot? {
        val raw = prefs.getString(prefix + "days", null) ?: return null
        return runCatching {
            Snapshot(OpenMeteo.parseForecast(raw), Instant.ofEpochMilli(prefs.getLong(prefix + "issued", 0)),
                cmaStation = prefs.getString(prefix + "label", null)).takeIf { it.visibleDays(now).isNotEmpty() }
        }.getOrNull()
    }

    fun newerCma(report: CmaReport, now: Instant): Snapshot? =
        listOf("cma_", "located_cma_").filter { prefs.getString(it + "station", null) == report.stationId }
            .mapNotNull { cachedCma(it, now) }.filter { it.updated > report.snapshot.updated }
            .maxByOrNull { it.updated }

    fun displaySnapshot(now: Instant = Instant.now()): Snapshot? {
        if (source == ForecastSource.CMA) {
            val city = selectedCity() ?: return null
            if (cmaStation(city) == null) return null
            val prefix = cmaPrefix(city)
            return cachedCma(prefix, now)
        }
        val local = if (followXiaomi) xiaomiSnapshot()?.takeIf { it.visibleDays(now).isNotEmpty() } else null
        if (local != null && xiaomiStatus == null) return local
        return selectedCity()?.let(::snapshot)?.takeIf { it.visibleDays(now).isNotEmpty() } ?: local
    }
}

internal object ForecastRepository {
    // Serialize manual and scheduled refreshes so a slower response cannot replace a newer one.
    @Synchronized
    fun refresh(
        context: Context,
        request: ForecastRequest,
        force: Boolean,
        readXiaomi: (Context, Boolean) -> XiaomiResult = XiaomiWeather::read,
        fetchOnline: (City) -> String = OpenMeteo::fetch,
        fetchCma: (City, String?) -> CmaReport = CmaWeather::fetch,
        locateCity: (Context) -> City? = TravelLocation::city
    ): Boolean {
        val store = ForecastStore(context)
        if (store.request() != request) return false
        if (request.source == ForecastSource.CMA) {
            val now = Instant.now()
            val checkLocation = request.autoLocate && (force || store.locationDue(now))
            val located = if (checkLocation) try {
                locateCity(context)
            } catch (error: Exception) {
                if (error is InterruptedException) { Thread.currentThread().interrupt(); return true }
                null
            } else null
            if (store.request() != request) return false
            if (checkLocation && located == null) store.failedLocation(now)
            val city = located ?: request.city ?: return request.autoLocate && store.locationProblem
            if (!force && !checkLocation && !store.cmaProblem && store.displaySnapshot(now) != null &&
                store.cmaFetched(city) >= NightlyRefresh.lastDue(now)) return request.autoLocate && store.locationProblem
            return try {
                val station = store.cmaStation(city) ?: city.id.takeIf { it < 0 }?.let { (-it).toString() }
                val report = fetchCma(city, station)
                if (store.request() != request) return false
                val cached = store.newerCma(report, now)
                if (cached != null) {
                    store.saveCma(city, report.copy(snapshot = cached), now, located != null)
                    store.cmaProblem = true
                    return true
                }
                store.saveCma(city, report, Instant.now(), located != null)
                checkLocation && located == null
            } catch (error: Exception) {
                Log.w("ForecastRepository", "CMA refresh failed: ${error.javaClass.simpleName}")
                if (store.request() == request) store.cmaProblem = true
                true
            }
        }
        var localProblem: XiaomiStatus? = null
        if (request.followXiaomi) {
            val local = readXiaomi(context, force)
            if (store.request() != request) return false
            store.recordXiaomi(local)
            if (local.snapshot != null && local.problem == null) return false
            localProblem = local.problem
        }
        val city = request.city ?: return localProblem == XiaomiStatus.EMPTY
        val now = Instant.now()
        val cache = store.snapshot(city)
        if (!force && cache != null && cache.updated.isAfter(now.minusSeconds(30 * 60L)) &&
            cache.visibleDays(now).isNotEmpty()) return false
        return try {
            val body = fetchOnline(city)
            val received = Instant.now()
            val days = OpenMeteo.parseForecast(body).visibleDays(received)
            if (days.size != 4 || days.any { it.temperatures == null && it.code == null && it.rain == null }) {
                throw IllegalArgumentException("Incomplete four-day forecast")
            }
            if (store.request() == request) store.save(city, body, received)
            false
        } catch (error: Exception) {
            val problem = if (error is IOException) OnlineProblem.NETWORK else OnlineProblem.RESPONSE
            Log.w("ForecastRepository", "Online forecast refresh failed")
            if (store.request() != request) return false
            store.onlineProblem = problem
            true
        }
    }
}
