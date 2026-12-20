package io.github.auseam.weatherwidget

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.util.Log
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ExecutionException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

internal enum class XiaomiStatus { UNAVAILABLE, DENIED, EMPTY }

internal data class XiaomiResult(val snapshot: Snapshot? = null, val problem: XiaomiStatus? = null)

internal object XiaomiWeather {
    const val PACKAGE_NAME = "com.miui.weather2"
    private const val AUTHORITY = "weather"
    private const val LOG_TAG = "XiaomiForecast"
    private val columns = arrayOf("city_name", "publish_time", "day", "tmphighs", "tmplows",
        "forecast_type", "temperature_unit", "timestamp", "weathernamesfrom")
    private val queries = ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, SynchronousQueue())
    private val cancellations = ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, SynchronousQueue())

    fun read(context: Context, force: Boolean): XiaomiResult {
        val provider = context.packageManager.resolveContentProvider(AUTHORITY, 0)
        if (provider?.packageName != PACKAGE_NAME) return XiaomiResult(problem = XiaomiStatus.UNAVAILABLE)
        if (!provider.exported) return XiaomiResult(problem = XiaomiStatus.DENIED)

        val cancellation = CancellationSignal()
        val local = AtomicReference<Snapshot?>()
        val task = try {
            queries.submit<Snapshot?> {
                val cached = try {
                    query(context, "2", cancellation)
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
                local.set(cached)
                if (!force && cached != null && cached.updated.isAfter(Instant.now().minusSeconds(3600))) {
                    cached
                } else {
                    query(context, "1", cancellation) ?: cached
                }
            }
        } catch (_: RejectedExecutionException) {
            // A timed-out Binder call may still be finishing. Let the online fallback proceed.
            return XiaomiResult(problem = XiaomiStatus.EMPTY)
        }
        return try {
            val snapshot = task.get(5, TimeUnit.SECONDS)
            if (snapshot == null) XiaomiResult(problem = XiaomiStatus.EMPTY) else XiaomiResult(snapshot)
        } catch (error: ExecutionException) {
            val cached = local.get()
            Log.d(LOG_TAG, "Query failed: ${error.cause?.javaClass?.simpleName}")
            if (cached != null) XiaomiResult(cached) else XiaomiResult(
                problem = if (error.cause is SecurityException) XiaomiStatus.DENIED else XiaomiStatus.EMPTY
            )
        } catch (_: TimeoutException) {
            Log.d(LOG_TAG, "Provider query timed out")
            task.cancel(true)
            cancelQuery(cancellation)
            local.get()?.let { XiaomiResult(it) } ?: XiaomiResult(problem = XiaomiStatus.EMPTY)
        } catch (_: InterruptedException) {
            task.cancel(true)
            cancelQuery(cancellation)
            Thread.currentThread().interrupt()
            XiaomiResult(problem = XiaomiStatus.EMPTY)
        }
    }

    private fun cancelQuery(signal: CancellationSignal) {
        // Binder cancellation can itself block. The independent bounded executor keeps
        // both the caller and the online fallback responsive.
        runCatching { cancellations.execute { signal.cancel() } }
    }

    private fun query(context: Context, type: String, cancellation: CancellationSignal): Snapshot? {
        // The last segment requests only a city name, without street-level location.
        val uri = Uri.parse("content://$AUTHORITY/actualWeatherData/$type/1")
        val started = android.os.SystemClock.elapsedRealtime()
        val cursor = try {
            context.contentResolver.query(uri, columns, null, null, null, cancellation)
        } catch (error: RuntimeException) {
            Log.d(LOG_TAG, "Mode $type rejected: ${error.javaClass.simpleName}")
            throw error
        }
        if (cursor == null) {
            Log.d(LOG_TAG, "Mode $type returned no cursor in ${android.os.SystemClock.elapsedRealtime() - started} ms")
            return null
        }
        return cursor.use {
            val rows = mutableListOf<XiaomiDailyRow>()
            while (rows.size < 6 && cursor.moveToNext()) {
                rows.add(XiaomiDailyRow(
                    cursor.text("city_name").orEmpty(),
                    cursor.text("publish_time"),
                    cursor.text("day")?.trim()?.toIntOrNull(),
                    cursor.text("tmphighs"),
                    cursor.text("tmplows"),
                    cursor.text("forecast_type"),
                    cursor.text("temperature_unit") == "0",
                    cursor.text("timestamp"),
                    cursor.text("weathernamesfrom")
                ))
            }
            val snapshot = XiaomiDailyForecast.parse(rows, Instant.now(), ZoneId.systemDefault())
            val counts = "rows=${rows.size}, offsets=${rows.count { it.offset != null }}," +
                " labels=${rows.count { it.city.isNotBlank() }}," +
                " issueTime=${rows.count { it.forecastPublished?.toLongOrNull() != null }}," +
                " highs=${rows.count { !it.high.isNullOrBlank() }}," +
                " lows=${rows.count { !it.low.isNullOrBlank() }}"
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            Log.d(LOG_TAG, "Mode $type in $elapsed ms: $counts, usable=${snapshot != null}")
            snapshot
        }
    }

    private fun Cursor.text(column: String): String? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getString(index) else null
    }
}
