package io.github.auseam.weatherwidget

import android.content.Context
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CmaWeatherTest {
    private val city = City(1808926, "杭州 · 浙江 · 中国", 30.23, 120.16)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val morning = Instant.parse("2026-12-02T03:00:00Z")

    private fun response(now: Instant): JSONObject {
        val start = now.atZone(zone)
        val rows = JSONArray()
        listOf("晴", "阴", "多云", "多云", "小雨", "雷阵雨").forEachIndexed { index, label ->
            val day = start.plusDays(index.toLong()).format(DateTimeFormatter.ofPattern("uuuu/MM/dd"))
            rows.put(JSONObject().put("date", day).put("high", 26).put("low", 20)
                .put("dayText", label).put("nightText", "小雨"))
        }
        val place = JSONObject().put("id", "58457").put("name", "杭州").put("latitude", 30.24).put("longitude", 120)
        return JSONObject().put("code", 0).put("data", JSONObject().put("location", place)
            .put("lastUpdate", start.format(DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm"))).put("daily", rows))
    }

    @Test fun fridayAndSaturdayUseDatedDaytimeRows() {
        val json = response(morning)
        val days = CmaWeather.parse(json.toString(), "58457", city, morning)!!.snapshot.visibleDays(morning)
        assertEquals(listOf("2026-12-02","2026-12-03","2026-12-04","2026-12-05"), days.map { it.date.toString() })
        assertEquals(listOf(0,3,2,2), days.map { it.code })
        assertNull(CmaWeather.parse(json.toString(), "12345", city, morning))
        assertNull(CmaWeather.parse(json.toString(), "58457", city.copy(latitude = 44.0), morning))
        assertNull(CmaWeather.parse(json.toString(), "58457", city, morning.plusSeconds(90000)))
        json.getJSONObject("data").getJSONArray("daily").remove(2)
        assertNull(CmaWeather.parse(json.toString(), "58457", city, morning))
    }

    @Test fun offlineKeepsCmaAndRetryUpdatesActualFourColumnViews() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ForecastStore(context)
        store.selectCity(city)
        store.source = ForecastSource.CMA
        val now = Instant.now()
        val report = CmaWeather.parse(response(now).toString(), "58457", city, now)!!
        val req = store.request()
        assertFalse(ForecastRepository.refresh(context, req, true, fetchCma = { _, _ -> report }))
        assertTrue(ForecastRepository.refresh(context, req, true, fetchCma = { _, _ -> throw java.io.IOException() }))
        assertEquals("杭州", store.displaySnapshot()!!.cmaStation)
        assertTrue(store.cmaProblem)
        assertFalse(ForecastRepository.refresh(context, req, true, fetchCma = { _, station ->
            assertEquals("58457", station)
            report
        }))
        assertFalse(store.cmaProblem)
        val card = ForecastViews.create(context).apply(context, FrameLayout(context))
        val cols = card.findViewById<LinearLayout>(R.id.forecast_columns)
        assertEquals(listOf("晴","阴","多云","多云"), (0..3).map {
            cols.getChildAt(it).findViewById<TextView>(R.id.forecast_condition).text.toString()
        })
        store.selectCity(city.copy(id = 123))
        assertNull(store.displaySnapshot())
    }

    @Test fun rolloverRechecksNewFourthDay() {
        val json = response(morning)
        json.getJSONObject("data").getJSONArray("daily").getJSONObject(4).put("dayText", "-")
        val snapshot = CmaWeather.parse(json.toString(), "58457", city, morning)!!.snapshot
        assertEquals(4, snapshot.visibleDays(morning).size)
        assertTrue(snapshot.visibleDays(morning.plusSeconds(86400)).isEmpty())
    }

    @Test fun olderReportRetriesWithoutReplacingTheCurrentForecast() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ForecastStore(context)
        store.source = ForecastSource.CMA
        store.selectCity(city)
        val now = Instant.now()
        val report = CmaWeather.parse(response(now).toString(), "58457", city, now)!!
        store.saveCma(city, report, now)
        val older = report.copy(snapshot = report.snapshot.copy(updated = report.snapshot.updated.minusSeconds(3600)))
        assertTrue(ForecastRepository.refresh(context, store.request(), true, fetchCma = { _, _ -> older }))
        assertEquals(report.snapshot.updated, store.displaySnapshot()!!.updated)
        var tried = false
        assertFalse(ForecastRepository.refresh(context, store.request(), false, fetchCma = { _, _ ->
            tried = true
            report
        }))
        assertTrue(tried)
    }

    @Test fun travelCommitsNewCityOnlyWithUsableForecastAndRestoresManualCity() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ForecastStore(context)
        store.selectCity(city)
        store.source = ForecastSource.CMA
        val now = Instant.now()
        val hangzhou = CmaWeather.parse(response(now).toString(), "58457", city, now)!!
        store.saveCma(city, hangzhou, now)
        store.autoLocate = true
        val xiamen = City(-59134, "厦门 · 福建", 24.4833, 118.0833)
        val raw = response(now).apply {
            getJSONObject("data").getJSONObject("location").put("id", "59134").put("name", "厦门")
                .put("latitude", 24.48).put("longitude", 118.08)
        }
        val target = CmaWeather.parse(raw.toString(), "59134", xiamen, now)!!
        assertTrue(ForecastRepository.refresh(context, store.request(), false,
            locateCity = { xiamen }, fetchCma = { _, _ -> throw java.io.IOException() }))
        assertEquals("杭州", store.displaySnapshot()!!.cmaStation)
        assertFalse(ForecastRepository.refresh(context, store.request(), false, locateCity = { xiamen },
            fetchCma = { candidate, id -> assertEquals(xiamen, candidate); assertEquals("59134", id); target }))
        assertEquals(xiamen, store.selectedCity())
        assertEquals("厦门", store.displaySnapshot()!!.cmaStation)
        assertFalse(ForecastRepository.refresh(context, store.request(), false,
            locateCity = { error("Already located for this night") }, fetchCma = { _, _ -> error("Already fetched") }))
        assertTrue(ForecastRepository.refresh(context, store.request(), true, locateCity = { null },
            fetchCma = { candidate, _ -> assertEquals(xiamen, candidate); target }))
        assertTrue(store.locationProblem)
        assertEquals("厦门", store.displaySnapshot()!!.cmaStation)
        store.autoLocate = false
        assertEquals(city, store.selectedCity())
        assertEquals("杭州", store.displaySnapshot()!!.cmaStation)
        store.autoLocate = true
        assertEquals(city, store.selectedCity())
        assertTrue(ForecastRepository.refresh(context, store.request(), false, locateCity = { null },
            fetchCma = { _, _ -> hangzhou }))
        assertTrue(ForecastRepository.refresh(context, store.request(), false,
            locateCity = { throw AssertionError("Cooling down") }, fetchCma = { _, _ -> throw AssertionError("Valid fallback") }))
        assertEquals("杭州", store.displaySnapshot()!!.cmaStation)
        val later = Instant.now().plusSeconds(31 * 60)
        assertTrue(store.locationDue(later))
    }

    @Test fun rejectsOlderSameStationAcrossCityIdsAndMatchesMunicipalStations() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ForecastStore(context)
        store.selectCity(city)
        store.source = ForecastSource.CMA
        val now = Instant.now()
        val report = CmaWeather.parse(response(now).toString(), "58457", city, now)!!
        store.saveCma(city, report, now)
        store.autoLocate = true
        assertTrue(ForecastRepository.refresh(context, store.request(), false, locateCity = { city.copy(id = -58457) },
            fetchCma = { _, _ -> report.copy(snapshot = report.snapshot.copy(updated = now.minusSeconds(7200))) }))
        assertEquals(report.snapshot.updated, store.displaySnapshot()!!.updated)
        store.autoLocate = false
        store.selectCity(city.copy(id = 1234))
        assertTrue(ForecastRepository.refresh(context, store.request(), true,
            fetchCma = { _, _ -> report.copy(snapshot = report.snapshot.copy(updated = now.minusSeconds(7200))) }))
        assertEquals(report.snapshot.updated, store.displaySnapshot()!!.updated)
        val station = City(-58367, "徐家汇 · 上海", 31.18, 121.43)
        assertEquals(station, TravelLocation.match(listOf(station), 31.2, 121.5, "上海"))
        assertNull(TravelLocation.match(listOf(station), 30.23, 120.17, null))
    }

    @Test fun actualLocationPathAcceptsFreshCoarseFixOnlyWithBackgroundPermission() {
        val context: android.app.Application = RuntimeEnvironment.getApplication()
        val app = org.robolectric.Shadows.shadowOf(context)
        app.grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        assertNull(TravelLocation.city(context))
        app.grantPermissions(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val manager = context.getSystemService(android.location.LocationManager::class.java)
        val gps = org.robolectric.Shadows.shadowOf(manager)
        gps.setLocationEnabled(true)
        gps.setProviderEnabled("network", true)
        val elapsed = android.os.SystemClock.elapsedRealtimeNanos()
        val fix = android.location.Location("network").apply {
            latitude = 24.48; longitude = 118.08; accuracy = 2000f; elapsedRealtimeNanos = elapsed
        }
        gps.setLastKnownLocation("network", fix)
        assertEquals(-59134L, TravelLocation.city(context)?.id)
        assertFalse(TravelLocation.usable(fix, elapsed + java.util.concurrent.TimeUnit.MINUTES.toNanos(16)))
        assertFalse(TravelLocation.usable(fix, elapsed - 1))
    }

    @Test fun nightTargetSurvivesMidnightAndDelayedExecution() {
        val due = Instant.parse("2026-12-01T19:30:00Z")
        assertEquals(due, NightlyRefresh.nextDue(due.minusSeconds(1), zone))
        assertEquals(due, NightlyRefresh.lastDue(due, zone))
        assertEquals(due, NightlyRefresh.lastDue(due.plusSeconds(5 * 3600L), zone))
        assertEquals(due.plusSeconds(86400), NightlyRefresh.nextDue(due.plusSeconds(5 * 3600L), zone))
    }
}
