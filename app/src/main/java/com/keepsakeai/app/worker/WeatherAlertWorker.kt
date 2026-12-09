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
        runCatching { tripHeadsUp(c) }
        return Result.success()
    }

    /** A trip starting in 1 to 3 days: its forecast and what to pack, once. */
    private suspend fun tripHeadsUp(c: Context) {
        val app = c.applicationContext as com.keepsakeai.app.MindSpaceApp
        val today = java.time.LocalDate.now()
        app.database.dao().getAllMemories().mapNotNull { com.keepsakeai.app.travel.Trips.tripFor(app, it) }
            .filter { t -> t.start != null && t.end != null && java.time.temporal.ChronoUnit.DAYS.between(today, t.start) in 1..3 }
            .forEach { t ->
                val w = WeatherRepo.forecastFor(c, t.destination) ?: return@forEach
                val days = com.keepsakeai.app.weather.TripWeather.tripDays(w, t.start!!, t.end!!)
                if (days.isEmpty()) return@forEach
                val alert = com.keepsakeai.app.weather.WeatherAlert("trip_${t.memoryId}_${t.start}", "Weather for ${t.destination}", "", severe = false)
                if (WeatherRepo.unsent(c, listOf(alert)).isEmpty()) return@forEach
                val pack = com.keepsakeai.app.weather.TripWeather.packing(days)
                val text = com.keepsakeai.app.weather.TripWeather.headline(t.destination, days) +
                    (if (pack.isEmpty()) "" else " Pack: " + pack.joinToString("; ") { it.substringBefore(":").replaceFirstChar { ch -> ch.lowercase() } } + ".")
                Notifier.show(c, Notifier.WEATHER_DAILY, ("trip" + t.memoryId).hashCode(), "🧳 ${t.destination}: the weather while you're there", text, openTab = "home")
            }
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
