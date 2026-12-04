package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.notify.Notifier
import com.keepsakeai.app.travel.Trips
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** On the day: each morning of a trip, what's planned for today. Runs at 7:30 and books the next morning. */
class TripDayWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MindSpaceApp
        val today = LocalDate.now()
        runCatching { morning(app, today) }
        // Book tomorrow's, after this run finishes (replacing ourselves mid-run would cancel us).
        schedule(app, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "trip_day"
        val MORNING: LocalTime = LocalTime.of(7, 30)

        suspend fun morning(app: MindSpaceApp, today: LocalDate) {
            val memories = app.database.dao().getRecentMemories(2000)
            memories.mapNotNull { m -> Trips.tripFor(app, m)?.let { m to it } }.forEach { (m, t) ->
                val s = Trips.status(t, today) as? Trips.Status.OnTrip ?: return@forEach
                if (Trips.sentDay(app, t.memoryId, today)) return@forEach
                val spots = CoverPhotos.tripSpots(m).map { it.name }
                val todays = Trips.forDay(spots, s.day, s.of)
                val title = "Day ${s.day} in ${t.destination}" + if (s.day == s.of && s.of > 1) " · last day" else ""
                val text = if (todays.isNotEmpty()) "Today: ${todays.joinToString(", ")}. Tap for directions and your bookings."
                else "Have a lovely day. Tap for your plan and bookings."
                Notifier.show(app, Notifier.REMINDERS, ("tripday${t.memoryId}").hashCode(), title, text, openMemoryId = t.memoryId)
                com.keepsakeai.app.delight.NewForYou.add(app, title, text, t.memoryId)
                Trips.markSentDay(app, t.memoryId, today)
            }
        }

        /** Next 7:30 am (today's, if it's not past yet). */
        fun nextMorning(now: LocalDateTime): LocalDateTime =
            now.toLocalDate().atTime(MORNING).let { if (it.isAfter(now)) it else it.plusDays(1) }

        /** On app start KEEP the one already booked; from the worker, queue the next after it. */
        fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
            val now = LocalDateTime.now()
            val delay = java.time.Duration.between(now, nextMorning(now)).toMillis()
            val req = OneTimeWorkRequestBuilder<TripDayWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, req)
        }
    }
}
