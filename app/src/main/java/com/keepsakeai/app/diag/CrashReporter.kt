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

    /** The report from the last crash, if there is one waiting. */
    fun pending(context: Context): String? = file(context).takeIf { it.exists() }?.readText()?.ifBlank { null }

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
