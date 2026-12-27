package com.keepsakeai.app.diag

import android.content.Context
import android.content.Intent
import android.os.Build
import com.keepsakeai.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * When trove crashes, keep what happened (the error, the device, the Android version) and offer to share it the
 * next time it opens. Nothing leaves the phone unless you choose to send it.
 */
object CrashReporter {
    private const val FILE = "last-crash.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file(app).writeText(report(thread.name, error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** The report from the last crash, if there is one waiting: our own, or one Android recorded. */
    fun pending(context: Context): String? =
        file(context).takeIf { it.exists() }?.readText()?.ifBlank { null } ?: systemExit(context)

    /**
     * Closures our handler never sees: Android 17's memory limiter, running out of memory, "not responding" (ANR),
     * or a crash in native code. Android keeps a record of why the app last stopped; report the new bad ones once.
     */
    private fun systemExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return null
            val last = am.getHistoricalProcessExitReasons(context.packageName, 0, 5).firstOrNull() ?: return null
            val prefs = context.getSharedPreferences("crash_reporter", Context.MODE_PRIVATE)
            if (last.timestamp <= prefs.getLong("seen_exit", 0L)) return null
            prefs.edit().putLong("seen_exit", last.timestamp).apply()
            val why = exitReason(last.reason, last.description, last.importance) ?: return null
            buildString {
                appendLine("trove crash report (recorded by Android)")
                appendLine("When: " + SimpleDateFormat("d MMM yyyy, h:mm:ss a", Locale.ENGLISH).format(Date(last.timestamp)))
                appendLine("App: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
                appendLine(deviceLine())
                appendLine("Why: $why")
                last.description?.takeIf { it.isNotBlank() }?.let { appendLine("Details: $it") }
                appendLine("Memory at the time: ${last.pss / 1024} MB PSS, ${last.rss / 1024} MB RSS")
                appendLine("trove was: ${importanceLabel(last.importance)} (${last.importance})")
                // ANRs and native crashes come with a trace; the top of it is what matters.
                runCatching { last.traceInputStream?.bufferedReader()?.use { r -> r.lineSequence().take(60).toList() } }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }?.let { appendLine(); append(it.joinToString("\n")) }
            }
        }.getOrNull()
    }

    /**
     * A plain description of an exit worth reporting, or null for ordinary ones (you closed it, an update, or Android
     * clearing trove out of the background to make room, which every app goes through and loses nothing).
     * [importance] is how visible trove was (100 on screen, 200 visible, 400 and up in the background).
     */
    fun exitReason(reason: Int, description: String?, importance: Int = 100): String? = when {
        description?.contains("MemoryLimiter", ignoreCase = true) == true -> "closed by Android's memory limiter (using too much memory)"
        reason == 6 -> "not responding (ANR)" // ApplicationExitInfo.REASON_ANR
        reason == 5 -> "crashed in native code" // REASON_CRASH_NATIVE
        reason == 3 && importance > 200 -> null // REASON_LOW_MEMORY while in the background: routine
        reason == 3 && importance <= 100 -> "closed because the phone ran low on memory while you were using it" // REASON_LOW_MEMORY
        // 125 a running service (song search, a voice note, Quick Snap), 200 visible behind another window.
        reason == 3 -> "closed because the phone ran low on memory while trove was still active behind another app"
        reason == 9 -> "closed for using too many resources" // REASON_EXCESSIVE_RESOURCE_USAGE
        reason == 7 -> "failed to start" // REASON_INITIALIZATION_FAILURE
        else -> null
    }

    /** How visible trove was when it closed, in plain words, so a report shows whether you were in it. */
    fun importanceLabel(importance: Int): String = when {
        importance <= 100 -> "on screen"
        importance <= 125 -> "running a service in the background"
        importance <= 200 -> "visible behind another window"
        importance <= 230 -> "doing something you'd notice in the background"
        else -> "in the background"
    }

    fun clear(context: Context) { file(context).delete() }

    fun report(threadName: String, error: Throwable): String = buildString {
        appendLine("trove crash report")
        appendLine("When: " + SimpleDateFormat("d MMM yyyy, h:mm:ss a", Locale.ENGLISH).format(Date()))
        appendLine("App: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
        appendLine(deviceLine())
        appendLine("Thread: $threadName")
        appendLine()
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        // Plenty for the cause and where it happened; long traces are cut so they fit in a message.
        append(sw.toString().lines().take(80).joinToString("\n"))
    }

    fun deviceLine(): String =
        "Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" +
            (Build.DISPLAY?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")

    /** Opens the share sheet with the report, so it can go to whoever looks after the app. */
    fun share(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "trove crash report")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, "Send crash report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
