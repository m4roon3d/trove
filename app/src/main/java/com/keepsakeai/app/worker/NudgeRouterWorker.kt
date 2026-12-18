package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.MainActivity
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.intents.engine.NudgeRouter
import com.keepsakeai.app.notify.Notifier
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Every 2 hours: asks [NudgeRouter] whether an open intent deserves a nudge right now, and sends it. */
class NudgeRouterWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { run(applicationContext as MindSpaceApp) }
        return Result.success()
    }

    companion object {
        private const val NAME = "intent_nudges"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NudgeRouterWorker>(2, TimeUnit.HOURS).build()
            )
        }

        suspend fun run(app: MindSpaceApp) {
            // Friday 3–9pm: make sure the weekend planner gets its turn (agents only run every 12 hours).
            runCatching {
                val t = LocalDateTime.now()
                val wk = "${t.toLocalDate().plusDays(1).get(java.time.temporal.IsoFields.WEEK_BASED_YEAR)}w${t.toLocalDate().plusDays(1).get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"
                val inbox = com.keepsakeai.app.agent.AgentInbox(app)
                if (t.dayOfWeek == java.time.DayOfWeek.FRIDAY && t.hour in 15..21 && inbox.enabled(com.keepsakeai.app.agent.AgentId.WEEKEND) && !inbox.seen("weekend:$wk"))
                    com.keepsakeai.app.agent.AgentWork.runNow(app, com.keepsakeai.app.agent.AgentId.WEEKEND)
            }
            // After an outing with nobody named: ask once, outside quiet hours.
            runCatching {
                val t = LocalDateTime.now()
                if (!NudgeRouter.quiet(t)) {
                    val wp = app.getSharedPreferences("whos_with", Context.MODE_PRIVATE)
                    val done = wp.getStringSet("done", emptySet()).orEmpty() + wp.getStringSet("asked", emptySet()).orEmpty()
                    val all = app.database.dao().getRecentMemories(1500)
                    val now = System.currentTimeMillis()
                    com.keepsakeai.app.places.WhosWith.pending(all.filter { now - it.createdAt < 4 * 86_400_000L }, all, emptyList(), done, now)?.let { ask ->
                        Notifier.show(app, Notifier.REMINDERS, ask.key.hashCode(), "Who were you with at ${ask.outing.venue}?",
                            "Tap to add them. It helps your journal and splitting the bill.", openTab = "home")
                        wp.edit().putStringSet("asked", (wp.getStringSet("asked", emptySet()).orEmpty() + ask.key).toList().takeLast(200).toSet()).apply()
                    }
                }
            }
            val prefs = app.getSharedPreferences(NAME, Context.MODE_PRIVATE)
            val zone = ZoneId.systemDefault()
            val now = LocalDateTime.now(zone)
            val nowMs = System.currentTimeMillis()
            val today = LocalDate.now(zone).toString()
            val sentToday = if (prefs.getString("day", "") == today) prefs.getInt("sent", 0) else 0
            val used = prefs.getStringSet("slots", emptySet()).orEmpty()

            val dao = app.database.dao()
            val open = dao.openIntents()
            if (open.isEmpty()) return
            val start = now.toLocalDate().atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
            val end = now.toLocalDate().atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
            val eveningFree = com.keepsakeai.app.calendar.CalendarReader.hasPermission(app) &&
                runCatching { com.keepsakeai.app.calendar.CalendarReader.events(app, start, end).none { !it.allDay } }.getOrDefault(false)

            val plans = NudgeRouter.plan(open, now, nowMs, eveningFree, used, sentToday)
            if (plans.isEmpty()) return

            val words = if (app.apiKeyStore.geminiKey.isNotBlank()) {
                app.mindPilotClient.webAnswerRaw(NudgeRouter.prompt(plans, now), feature = "intent nudges")
                    ?.let { NudgeRouter.parse(it, plans.size) } ?: List(plans.size) { null }
            } else List(plans.size) { null }

            plans.forEachIndexed { idx, p ->
                val (title, text) = words[idx] ?: NudgeRouter.template(p)
                Notifier.show(app, Notifier.REMINDERS, p.slot.hashCode(), title, text, openOverlay = MainActivity.OVERLAY_INTENTS)
                p.intents.forEach { i -> dao.updateIntent(i.copy(lastNudgedAt = nowMs)) }
            }
            // Keep only recent slot keys.
            val keep = (used + plans.map { it.slot }).toList().takeLast(40).toSet()
            prefs.edit().putString("day", today).putInt("sent", sentToday + plans.size).putStringSet("slots", keep).apply()
        }
    }
}
