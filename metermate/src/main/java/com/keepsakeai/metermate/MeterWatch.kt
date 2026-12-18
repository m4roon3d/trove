package com.keepsakeai.metermate

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Meter Mate's own warnings and nudges. It stands alone: nothing goes to trove or any other app. */
object MeterWatch {
    private const val CHANNEL = "meter"

    /** The warning for this cycle, or null when all's well. */
    fun warning(c: Cycle, plan: Plan): String? {
        val p = c.projected.roundToInt()
        return when (c.outlook) {
            Outlook.LOSES_SCHEME -> "Heading for $p units, past 200. The whole bill becomes payable"
            Outlook.OVER_FREE -> "Heading for $p units, over your ${plan.freeUnits} free"
            Outlook.CLOSE -> "$p of ${plan.freeUnits} free units by bill day, keep to ${c.budgetPerDay?.let { "%.1f".format(it) } ?: "-"} a day"
            else -> null
        }
    }

    /** After every reading or plan change: warn once per cycle when the bill goes past the free limit. */
    fun check(context: Context) {
        val store = MeterStore(context)
        val plan = store.plan
        val c = MeterMath.cycle(store.readings(), plan, System.currentTimeMillis())
        val text = warning(c, plan) ?: return
        if (c.outlook in setOf(Outlook.OVER_FREE, Outlook.LOSES_SCHEME) && store.firstTime("warned:${plan.startMillis}:${c.outlook}")) {
            notify(context, 2, "Electricity over the free limit", text)
        }
    }

    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "meter_nudge", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NudgeWorker>(1, TimeUnit.DAYS).build(),
        )
    }

    fun notify(context: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Meter reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_meter).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }
}

/** Daily: a nudge to snap the meter when the last reading is 3+ days old, and the over-limit check. */
class NudgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = MeterStore(applicationContext)
        if (!store.plan.ready) return Result.success()
        val last = store.readings().maxOfOrNull { it.atMillis } ?: 0L
        val days = (System.currentTimeMillis() - last) / DAY_MS
        if (days >= 3 && store.firstTime("nudge:${last / DAY_MS}")) {
            MeterWatch.notify(applicationContext, 1, "Snap your meter", "It's been $days days. One photo keeps the bill estimate sharp.")
        }
        MeterWatch.check(applicationContext)
        return Result.success()
    }
}
