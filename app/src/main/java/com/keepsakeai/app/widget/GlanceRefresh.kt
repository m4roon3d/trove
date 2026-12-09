package com.keepsakeai.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Keeps the widget current without polling: it redraws when something happens (a to-do ticked, a reminder added,
 * an order notification) and at the moment its cards next change on their own (an event starting, sunset).
 */
object GlanceRefresh {
    private const val WORK = "glance_refresh"

    /** Redraw in a few seconds; several calls close together make one redraw. */
    fun soon(context: Context) {
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<GlanceRefreshWorker>().setInitialDelay(3, TimeUnit.SECONDS).build()
            )
        }
    }

    /**
     * Redraw at [at]. A plain (non-waking) alarm: if the screen is off it waits for the phone to wake, which is when
     * anyone could see the widget anyway.
     */
    fun at(context: Context, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 7301, Intent(context, GlanceAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            if (at == null) am.cancel(pi) else am.set(AlarmManager.RTC, at, pi)
        }
    }
}

class GlanceRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        TroveWidgets.updateAll(applicationContext)
        return Result.success()
    }
}

class GlanceAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { TroveWidgets.updateAll(context.applicationContext) } finally { done.finish() }
        }
    }
}
