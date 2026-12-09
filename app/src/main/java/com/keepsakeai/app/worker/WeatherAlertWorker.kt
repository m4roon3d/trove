package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.notify.Notifier
import com.keepsakeai.app.weather.WeatherRepo
import java.util.concurrent.TimeUnit

/**
 * Hourly: refresh the forecast and the official NDMA Sachet feed, and notify any alert not sent before
 * (rain soon, heavy rain, storms, strong wind, heat, a wet tomorrow, official warnings for where you are).
 */
class WeatherAlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        if (!WeatherRepo.alertsOn(c)) return Result.success()
        val w = runCatching { WeatherRepo.refresh(c) }.getOrNull() ?: return Result.success()
        runCatching { WeatherRepo.refreshOfficial(c) }
        runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(c) }
        WeatherRepo.unsent(c, WeatherRepo.alerts(c, w)).take(3).forEach { a ->
            Notifier.show(c, Notifier.WEATHER, ("weather" + a.key).hashCode(), a.title, a.text, openTab = "home")
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "weather_alerts"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<WeatherAlertWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
