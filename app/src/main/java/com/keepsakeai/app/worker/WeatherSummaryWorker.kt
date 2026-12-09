package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.notify.Notifier
import com.keepsakeai.app.weather.WeatherRepo
import com.keepsakeai.app.weather.WeatherSummary
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Each morning at the chosen hour: a friendly note on the day's weather. Re-schedules itself for the next day. */
class WeatherSummaryWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        if (!enabled(c)) return Result.success()
        try {
            val w = runCatching { WeatherRepo.refresh(c, force = true) }.getOrNull()
            val note = w?.let { WeatherSummary.compose(it, LocalDateTime.now()) }
            if (note != null) {
                val place = w?.place?.substringBefore(",")
                Notifier.show(c, Notifier.WEATHER_DAILY, 7_301, note.title, (place?.let { "$it: " } ?: "") + note.text, openTab = "home")
            }
        } finally {
            schedule(c)
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "weather_summary"
        private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("weather", Context.MODE_PRIVATE)

        fun enabled(c: Context) = prefs(c).getBoolean("summary_on", true)
        fun hour(c: Context) = prefs(c).getInt("summary_hour", 7)

        fun set(c: Context, on: Boolean, hour: Int = hour(c)) {
            prefs(c).edit().putBoolean("summary_on", on).putInt("summary_hour", hour).apply()
            if (on) schedule(c) else WorkManager.getInstance(c).cancelUniqueWork(NAME)
        }

        /** Next run at the chosen hour (today if it's still ahead, otherwise tomorrow). */
        fun schedule(c: Context) {
            if (!enabled(c)) return
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(hour(c), 0)
            if (!next.isAfter(now.plusMinutes(1))) next = next.plusDays(1)
            val req = OneTimeWorkRequestBuilder<WeatherSummaryWorker>()
                .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
