package io.github.auseam.weatherwidget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** One shared city and display setting, presented identically in each placed widget. */
class ForecastWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = ForecastViews.create(context, interactive = true)
        appWidgetIds.forEach { manager.updateAppWidget(it, views) }
        ForecastRefreshWorker.schedule(context)
    }

    override fun onDisabled(context: Context) {
        ForecastRefreshWorker.cancel(context)
    }

    companion object {
        internal fun component(context: Context) = ComponentName(context, ForecastWidgetProvider::class.java)

        internal fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(component(context))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, ForecastViews.create(context, interactive = true))
        }
    }
}

internal object ForecastViews {
    fun create(context: Context, interactive: Boolean = false): RemoteViews {
        val store = ForecastStore(context)
        val now = Instant.now()
        val snapshot = store.displaySnapshot(now)
        val days = snapshot?.visibleDays(now).orEmpty()
        val views = RemoteViews(context.packageName, R.layout.widget_forecast)
        views.setInt(R.id.widget_background, "setImageAlpha", widgetAlpha(store.opacity))
        views.removeAllViews(R.id.forecast_columns)
        if (days.isEmpty()) {
            val hasCity = store.selectedCity() != null
            val message = context.getString(when {
                !hasCity && store.source == ForecastSource.CMA && store.autoLocate -> R.string.location_pending
                !hasCity && !store.followXiaomi -> R.string.choose_city_prompt
                !hasCity && store.xiaomiStatus != null -> R.string.choose_backup_prompt
                else -> R.string.retry_widget
            })
            views.setViewVisibility(R.id.widget_message, View.VISIBLE)
            views.setTextViewText(R.id.widget_message, message)
            views.setContentDescription(R.id.widget_card, message)
        } else {
            views.setViewVisibility(R.id.widget_message, View.GONE)
            val metric = if (snapshot?.xiaomiCity != null || snapshot?.cmaStation != null) Metric.TEMPERATURE else store.metric
            val description = days.mapIndexed { index, day ->
                val column = RemoteViews(context.packageName, R.layout.widget_day)
                val dayName = when (index) {
                    0 -> context.getString(R.string.today)
                    1 -> context.getString(R.string.tomorrow)
                    else -> day.date.format(DateTimeFormatter.ofPattern("EEE", Locale.SIMPLIFIED_CHINESE))
                }
                val (icon, condition) = condition(day.code)
                val (value, spokenValue) = value(context, day, metric)
                column.setTextViewText(R.id.forecast_day, dayName)
                val label = day.conditionLabel ?: context.getString(
                    if (condition == R.string.unknown_condition) R.string.short_unknown else condition)
                column.setTextViewText(R.id.forecast_condition, label)
                column.setImageViewResource(R.id.forecast_icon, icon)
                column.setTextViewText(R.id.forecast_value, value)
                views.addView(R.id.forecast_columns, column)
                context.getString(R.string.day_description, dayName, day.conditionLabel ?: context.getString(condition), spokenValue)
            }
            views.setContentDescription(R.id.widget_card, description.joinToString("。"))
        }
        if (interactive) {
            val target = Intent(context, WeatherShortcutActivity::class.java)
            views.setOnClickPendingIntent(R.id.widget_card, PendingIntent.getActivity(
                context, 0, target, PendingIntent.FLAG_IMMUTABLE
            ))
        }
        return views
    }

    private fun value(context: Context, day: ForecastDay, metric: Metric): Pair<String, String> {
        val temperatures = day.temperatures
        if (metric == Metric.TEMPERATURE && temperatures != null) {
            val (high, low) = temperatures
            return context.getString(R.string.temperature_value, high, low) to
                context.getString(R.string.day_temperature_description, high, low)
        }
        if (metric == Metric.RAIN && day.rain != null) {
            return context.getString(R.string.rain_value, day.rain) to
                context.getString(R.string.day_rain_description, day.rain)
        }
        val missing = context.getString(R.string.missing_value)
        return missing to missing
    }

    // Based on ForecastWidgetService.kt and the Open-Meteo WMO weather code table.
    private fun condition(code: Int?): Pair<Int, Int> = when (code) {
        0 -> R.drawable.weather_sunny to R.string.clear
        1 -> R.drawable.weather_partly_cloudy to R.string.mainly_clear
        2 -> R.drawable.weather_cloudy to R.string.mixed_cloud
        3 -> R.drawable.weather_overcast to R.string.overcast
        45, 48 -> R.drawable.weather_fog to R.string.fog
        51, 53, 55 -> R.drawable.weather_drizzle to R.string.drizzle
        56, 57, 66, 67 -> R.drawable.weather_snowy_rainy to R.string.freezing_rain
        61 -> R.drawable.weather_drizzle to R.string.light_rain
        63, 80, 81 -> R.drawable.weather_rainy to R.string.rain
        65, 82 -> R.drawable.weather_pouring to R.string.heavy_rain
        71, 73, 77, 85 -> R.drawable.weather_snowy to R.string.snow
        75, 86 -> R.drawable.weather_snowy_heavy to R.string.snow
        95, 96, 97, 99 -> R.drawable.weather_lightning_rainy to R.string.storm
        XiaomiDailyForecast.SLEET -> R.drawable.weather_snowy_rainy to R.string.sleet
        XiaomiDailyForecast.HAIL -> R.drawable.weather_hail to R.string.hail
        XiaomiDailyForecast.DUST -> R.drawable.weather_fog to R.string.dust
        XiaomiDailyForecast.HAZE -> R.drawable.weather_fog to R.string.haze
        else -> R.drawable.weather_unknown to R.string.unknown_condition
    }
}

// Keep the image alpha separate from text and icons, as in the ParcelWidget.
internal fun widgetAlpha(opacity: Int): Int = (opacity.coerceIn(0, 100) * 255.0 / 100).roundToInt()

internal fun xiaomiWeatherIntent(context: Context): Intent? =
    context.packageManager.getLaunchIntentForPackage(XiaomiWeather.PACKAGE_NAME)

class WeatherShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = ForecastStore(this)
        val xiaomiIntent = if (store.displaySnapshot() != null && store.openXiaomi) xiaomiWeatherIntent(this) else null
        val settings = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(xiaomiIntent ?: settings)
        } catch (_: ActivityNotFoundException) {
            startActivity(settings)
        } catch (_: SecurityException) {
            startActivity(settings)
        }
        finish()
    }
}
