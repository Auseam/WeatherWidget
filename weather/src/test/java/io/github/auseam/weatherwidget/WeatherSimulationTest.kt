package io.github.auseam.weatherwidget

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneId
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherSimulationTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.systemDefault()
    private val now = Instant.now()
    private val hangzhou = City(1808926, "杭州", 30.23, 120.16)

    @Test fun normalXiaomiBinderQueryAndManualRefresh() {
        val called = Collections.synchronizedList(mutableListOf<String>())
        fakeXiaomi(called, denied = false)
        val result = XiaomiWeather.read(context, force = true)
        assertNull(result.problem)
        val snapshot = result.snapshot!!
        assertEquals("模拟城市", snapshot.xiaomiCity)
        assertEquals(listOf(0, 2, 3, 61), snapshot.forecast.days.map(ForecastDay::code))
        assertEquals(listOf("2", "1"), called)
        assertFalse(ForecastRepository.refresh(context, ForecastStore(context).request(), force = false))
        assertEquals("模拟城市", ForecastStore(context).displaySnapshot()?.xiaomiCity)
    }

    @Test fun permissionDenialFallsBackToChosenOnlineCity() {
        fakeXiaomi(Collections.synchronizedList(mutableListOf()), denied = true)
        val store = ForecastStore(context)
        store.selectCity(hangzhou)
        assertFalse(ForecastRepository.refresh(context, store.request(), force = true, fetchOnline = { onlineBody() }))
        assertEquals(XiaomiStatus.DENIED, store.xiaomiStatus)
        assertNull(store.displaySnapshot()?.xiaomiCity)
        assertEquals(6, store.displaySnapshot()?.forecast?.days?.size)
    }

    @Test fun rejectedNetworkRefreshKeepsAvailableXiaomiRowsAheadOfOnline() {
        fakeXiaomi(Collections.synchronizedList(mutableListOf()), denied = false, denyNetworkMode = true)
        val store = ForecastStore(context)
        store.selectCity(hangzhou)
        assertFalse(ForecastRepository.refresh(context, store.request(), force = true, fetchOnline = {
            error("A usable Xiaomi forecast already exists")
        }))
        assertEquals("模拟城市", store.displaySnapshot()?.xiaomiCity)
    }

    @Test fun transientXiaomiFailureAndOnlineTimeoutPreserveUsefulCache() {
        val store = ForecastStore(context)
        store.recordXiaomi(XiaomiResult(sample(listOf(0, 2, 3, 61))))
        val unavailable = { _: Context, _: Boolean -> XiaomiResult(problem = XiaomiStatus.EMPTY) }
        assertTrue(ForecastRepository.refresh(context, store.request(), true, readXiaomi = unavailable))
        assertEquals("模拟城市", store.displaySnapshot()?.xiaomiCity)
        store.selectCity(hangzhou)
        assertTrue(ForecastRepository.refresh(context, store.request(), true,
            readXiaomi = unavailable, fetchOnline = { throw SocketTimeoutException("synthetic") }))
        assertEquals(OnlineProblem.NETWORK, store.onlineProblem)
        assertEquals("模拟城市", store.displaySnapshot()?.xiaomiCity)
        assertFalse(ForecastRepository.refresh(context, store.request(), true,
            readXiaomi = unavailable, fetchOnline = { onlineBody() }))
        assertNotNull(store.displaySnapshot())
        assertNull(store.displaySnapshot()?.xiaomiCity)
        assertNull(store.onlineProblem)
    }

    @Test fun iconsAreVisuallyDistinctAndTransparencyTouchesOnlyBackground() {
        val store = ForecastStore(context)
        val dayIcons = storeAndRender(store, listOf(0, 2, 3, 61), 92, "weather-icons-a.png")
        val wetIcons = storeAndRender(store, listOf(65, 95, 63, null), 0, "weather-icons-b-transparent.png")
        assertEquals(8, (dayIcons + wetIcons).toSet().size)
        storeAndRender(store, listOf(0, 2, 65, 95), 50, "weather-opacity-50.png")
        storeAndRender(store, listOf(0, 2, 65, 95), 100, "weather-opacity-100.png")
    }

    private fun fakeXiaomi(called: MutableList<String>, denied: Boolean, denyNetworkMode: Boolean = false) {
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
            override fun query(
                uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?
            ): Cursor {
                called.add(uri.pathSegments[1])
                if (denied || denyNetworkMode && uri.pathSegments[1] == "1") {
                    throw SecurityException("synthetic normal-app denial")
                }
                assertEquals("1", uri.lastPathSegment)
                val columns = checkNotNull(projection).map { it }.toTypedArray()
                val cursor = MatrixCursor(columns)
                val codes = listOf(0, 1, 2, 11)
                for (day in 1..4) {
                    val cells = mapOf("city_name" to "模拟城市", "publish_time" to now.toEpochMilli(),
                        "timestamp" to now.toEpochMilli(), "day" to day, "tmphighs" to 27,
                        "tmplows" to 19, "forecast_type" to codes[day - 1], "temperature_unit" to 1)
                    cursor.addRow(columns.map(cells::get))
                }
                return cursor
            }
        }
        val info = ProviderInfo().apply {
            authority = "weather"
            name = provider.javaClass.name
            packageName = XiaomiWeather.PACKAGE_NAME
            enabled = true
            exported = true
            applicationInfo = ApplicationInfo().apply { packageName = XiaomiWeather.PACKAGE_NAME; enabled = true }
        }
        shadowOf(context.packageManager).addOrUpdateProvider(info)
        provider.attachInfo(context, info)
        ShadowContentResolver.registerProviderInternal("weather", provider)
    }

    private fun sample(codes: List<Int?>): Snapshot {
        val today = now.atZone(zone).toLocalDate()
        val days = codes.mapIndexed { i, code -> ForecastDay(today.plusDays(i.toLong()), code, 27.0, 19.0, null) }
        return Snapshot(Forecast(zone, days), now, "模拟城市")
    }

    private fun onlineBody(): String {
        val today = now.atZone(zone).toLocalDate()
        val dates = (0L..5).joinToString(",") { "\"${today.plusDays(it)}\"" }
        return """{"timezone":"${zone.id}","daily":{"time":[$dates],"weather_code":[0,1,2,3,61,80],
            "temperature_2m_max":[26,24,22,21,21,23],"temperature_2m_min":[18,17,17,16,16,18],
            "precipitation_probability_max":[0,15,70,90,60,20]}}"""
    }

    private fun storeAndRender(store: ForecastStore, codes: List<Int?>, opacity: Int, name: String): List<Int> {
        store.recordXiaomi(XiaomiResult(sample(codes)))
        store.opacity = opacity
        val parent = FrameLayout(context)
        parent.addView(ForecastViews.create(context).apply(context, parent))
        val width = 624
        val height = 96
        parent.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, width, height)
        val columns = parent.findViewById<LinearLayout>(R.id.forecast_columns)
        assertEquals(4, columns.childCount)
        assertEquals(1f, columns.alpha)
        val card = parent.findViewById<ImageView>(R.id.widget_background)
        assertEquals(widgetAlpha(opacity), card.imageAlpha)
        val iconHashes = (0 until columns.childCount).map { i ->
            val col = columns.getChildAt(i)
            val icon = col.findViewById<ImageView>(R.id.forecast_icon)
            val temp = col.findViewById<TextView>(R.id.forecast_value)
            assertEquals("27° / 19°", temp.text)
            assertEquals(0, temp.layout.getEllipsisCount(0))
            assertEquals(1f, icon.alpha)
            assertTrue(icon.drawable != null && icon.height > 0)
            val bitmap = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
            icon.draw(Canvas(bitmap))
            val pixels = IntArray(icon.width * icon.height)
            bitmap.getPixels(pixels, 0, icon.width, 0, 0, icon.width, icon.height)
            assertTrue(pixels.any { it ushr 24 != 0 })
            pixels.contentHashCode()
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        assertEquals(widgetAlpha(opacity), bitmap.getPixel(width / 2, height / 2) ushr 24)
        File("build/reports/weather", name).apply { parentFile.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return iconHashes
    }
}
