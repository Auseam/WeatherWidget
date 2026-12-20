package io.github.auseam.weatherwidget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import java.time.Duration
import java.time.Instant
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Unique work, including reads of Xiaomi's cached forecast while offline. */
class ForecastRefreshWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        val context = applicationContext
        if (AppWidgetManager.getInstance(context).getAppWidgetIds(ForecastWidgetProvider.component(context)).isEmpty()) {
            return Result.success()
        }
        val request = ForecastStore(context).request()
        if (request.source == ForecastSource.CMA) scheduleNight(context)
        return try {
            val shouldRetry = ForecastRepository.refresh(context, request, force = false)
            if (shouldRetry && runAttemptCount < 3) Result.retry() else Result.success()
        } catch (error: Exception) {
            Log.w("ForecastRefresh", "Weather refresh failed")
            if (runAttemptCount < 3) Result.retry() else Result.success()
        } finally {
            Handler(Looper.getMainLooper()).post { ForecastWidgetProvider.updateAll(context) }
        }
    }

    companion object {
        private const val PERIODIC = "weather-periodic"
        private const val IMMEDIATE = "weather-initial-v3"
        private const val PREVIOUS_IMMEDIATE = "weather-initial-v2"
        private const val LEGACY_IMMEDIATE = "weather-initial"

        private const val NIGHT = "cma-nightly-v3"
        private const val PREVIOUS_NIGHT = "cma-nightly"
        private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        private fun scheduleNight(context: Context) {
            val now = Instant.now()
            val due = NightlyRefresh.nextDue(now)
            val work = OneTimeWorkRequestBuilder<ForecastRefreshWorker>()
                .setInitialDelay(Duration.between(now, due)).setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES).addTag(NIGHT).build()
            WorkManager.getInstance(context).enqueueUniqueWork("$NIGHT-${due.epochSecond}", ExistingWorkPolicy.KEEP, work)
        }

        internal fun schedule(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.cancelAllWorkByTag(PREVIOUS_NIGHT)
            manager.cancelUniqueWork(PREVIOUS_IMMEDIATE)
            val cma = ForecastStore(context).source == ForecastSource.CMA
            if (cma) {
                scheduleNight(context)
                manager.cancelUniqueWork(PERIODIC)
            } else {
                manager.cancelAllWorkByTag(NIGHT)
                manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<ForecastRefreshWorker>(60, TimeUnit.MINUTES).build())
            }
            manager.cancelUniqueWork(LEGACY_IMMEDIATE)
            manager.enqueueUniqueWork(IMMEDIATE, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ForecastRefreshWorker>()
                    .apply { if (cma) {
                        setConstraints(connected)
                        setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                    } }.build())
        }

        internal fun cancel(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork(PERIODIC)
            manager.cancelUniqueWork(IMMEDIATE)
            manager.cancelUniqueWork(PREVIOUS_IMMEDIATE)
            manager.cancelAllWorkByTag(PREVIOUS_NIGHT)
            manager.cancelAllWorkByTag(NIGHT)
        }
    }
}
