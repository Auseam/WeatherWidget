package io.github.auseam.weatherwidget

import android.appwidget.AppWidgetManager
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class ForecastDeviceTest {
    @Test fun declaresFourByOneAndOfflineRedraw() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = AppWidgetManager.getInstance(context).installedProviders
            .single { it.provider == ForecastWidgetProvider.component(context) }
        assertEquals(1_800_000, info.updatePeriodMillis)
        if (Build.VERSION.SDK_INT >= 31) {
            assertEquals(4, info.targetCellWidth)
            assertEquals(1, info.targetCellHeight)
        }
    }

    @Test fun parsesNullsWithoutSubstitutingSunnyOrZero() {
        val day = OpenMeteo.parseForecast(forecastJson("null", "null")).days.first()
        assertNull(day.code)
        assertNull(day.high)
        assertNull(day.rain)
        assertNotNull(day.low)
    }

    @Test fun rendersOnlyFourColumnsAndAppliesMetricChoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val prefs = context.getSharedPreferences("forecast", android.content.Context.MODE_PRIVATE)
            prefs.edit().clear().commit()
            try {
                val store = ForecastStore(context)
                val city = City(1808926, "杭州", 30.23, 120.16)
                store.selectCity(city)
                store.save(city, forecastJson("40", "97"), Instant.now())
                val preview = FrameLayout(context)
                fun columns(): LinearLayout {
                    val view = ForecastViews.create(context).apply(context, preview)
                    assertEquals(View.GONE, view.findViewById<View>(R.id.widget_message).visibility)
                    return view.findViewById(R.id.forecast_columns)
                }
                val temperatures = columns()
                assertEquals(4, temperatures.childCount)
                val first = temperatures.getChildAt(0)
                assertEquals("今天", first.findViewById<TextView>(R.id.forecast_day).text)
                assertEquals("26° / 16°", first.findViewById<TextView>(R.id.forecast_value).text)
                store.metric = Metric.RAIN
                assertEquals("40%", columns().getChildAt(0).findViewById<TextView>(R.id.forecast_value).text)
                val active = ForecastViews.create(context).apply(context, preview)
                assertTrue(active.contentDescription.contains("雷阵雨"))
                store.selectCity(city.copy(id = 1816670, label = "北京"))
                val empty = ForecastViews.create(context).apply(context, preview)
                assertEquals(View.VISIBLE, empty.findViewById<View>(R.id.widget_message).visibility)
                assertTrue(empty.findViewById<LinearLayout>(R.id.forecast_columns).childCount == 0)
                ForecastViews.create(context).reapply(context, active)
                assertEquals("点此查看天气状态", active.contentDescription)

                store.selectCity(city)
                store.save(city, forecastJson("40", "3"), Instant.now().minusSeconds(86_401))
                ForecastViews.create(context).reapply(context, active)
                assertEquals("点此查看天气状态", active.contentDescription)
            } finally {
                prefs.edit().clear().commit()
            }
        }
    }

    @Test fun alphaChangesOnlyTheImageAndReappliesToTheExistingCard() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val prefs = context.getSharedPreferences("forecast", android.content.Context.MODE_PRIVATE)
            prefs.edit().clear().commit()
            try {
                val store = ForecastStore(context)
                val now = Instant.now()
                val zone = ZoneId.systemDefault()
                val today = now.atZone(zone).toLocalDate()
                val days = (0L..3).map { ForecastDay(today.plusDays(it), 0, 27.0, 19.0, null) }
                store.recordXiaomi(XiaomiResult(Snapshot(Forecast(zone, days), now, "杭州")))
                val holder = FrameLayout(context)
                val card = ForecastViews.create(context).apply(context, holder)
                val alpha = card.findViewById<ImageView>(R.id.widget_background)
                assertEquals(235, alpha.imageAlpha)
                for ((opacity, expected) in listOf(0 to 0, 50 to 128, 100 to 255)) {
                    store.opacity = opacity
                    ForecastViews.create(context).reapply(context, card)
                    val columns = card.findViewById<LinearLayout>(R.id.forecast_columns)
                    assertEquals(expected, alpha.imageAlpha)
                    assertEquals(4, columns.childCount)
                    assertEquals("27° / 19°", columns.getChildAt(0).findViewById<TextView>(R.id.forecast_value).text)
                    assertEquals(1f, columns.alpha)
                }
            } finally {
                prefs.edit().clear().commit()
            }
        }
    }

    private fun forecastJson(rain: String, weather: String): String {
        val start = LocalDate.now(ZoneId.of("Asia/Shanghai"))
        val dates = (0L..3).joinToString(",") { "\"${start.plusDays(it)}\"" }
        val firstHigh = if (weather == "null") "null" else "25.8"
        val firstCode = weather
        return """
            {"timezone":"Asia/Shanghai", "daily":{
            "time":[$dates],"weather_code":[$firstCode,2,61,85],
            "temperature_2m_max":[$firstHigh,27,22,14],
            "temperature_2m_min":[16,19,14,7],
            "precipitation_probability_max":[$rain,20,90,55]}}
        """.trimIndent()
    }
}
