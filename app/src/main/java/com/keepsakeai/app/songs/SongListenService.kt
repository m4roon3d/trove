package com.keepsakeai.app.songs

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.keepsakeai.app.MainActivity
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Listens for up to 30 seconds while you're in another app (started by you: the tile, or the button in trove),
 * then names the song in a notification with Save. Android shows the mic indicator and this notification while it listens.
 */
class SongListenService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { finish(); return START_NOT_STICKY }
        }
        if (recorder != null) return START_NOT_STICKY
        channel(this)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_song)
            .setContentTitle("Listening for a song…")
            .setContentText("Up to ${Songs.MAX_SECONDS} seconds. Hold the phone near the music.")
            .setOngoing(true)
            .addAction(0, "Stop and identify", PendingIntent.getService(this, 1, Intent(this, SongListenService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE))
            .build()
        val ok = runCatching {
            ServiceCompat.startForeground(this, LISTEN_ID, n, if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        }.isSuccess
        if (!ok) { stopSelf(); return START_NOT_STICKY }
        val f = Songs.clipFile(this)
        recorder = runCatching { Songs.recorder(this, f).also { it.start() } }.getOrNull()
        if (recorder == null) {
            notify(RESULT_ID, "Couldn't use the microphone", "Open trove and allow the microphone, then try again.")
            stopSelf(); return START_NOT_STICKY
        }
        file = f
        job = scope.launch { delay(Songs.MAX_SECONDS * 1000L); finish() }
        return START_NOT_STICKY
    }

    /** Stop recording, ask Gemini, say what it is. */
    private fun finish() {
        job?.cancel()
        val r = recorder ?: run { stopSelf(); return }
        recorder = null
        runCatching { r.stop() }
        r.release()
        val f = file
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        scope.launch {
            val app = application as MindSpaceApp
            val bytes = f?.let { runCatching { it.readBytes() }.getOrNull() }
            f?.delete()
            val (songs, error) = when {
                bytes == null || bytes.size < 4000 -> emptyList<Song>() to null
                else -> kotlinx.coroutines.withContext(Dispatchers.IO) {
                    runCatching { Songs.identifyOrError(app, bytes, humming = false) }.getOrElse { emptyList<Song>() to "Something went wrong. Try again." }
                }
            }
            when {
                error != null -> notify(RESULT_ID, "Couldn't check that song", error, openSongs = true)
                songs.isEmpty() -> notify(RESULT_ID, "Couldn't place that song", "Try closer to the speaker, or describe it in trove's song search.", openSongs = true)
                else -> {
                    SongStore.saveLast(this@SongListenService, songs)
                    val top = songs.first()
                    notify(RESULT_ID, top.label, listOf(top.album, top.year).filter { it.isNotBlank() }.joinToString(" · ")
                        .ifBlank { "Best guess" } + if (songs.size > 1) " · ${songs.size - 1} more guess${if (songs.size > 2) "es" else ""}" else "",
                        openSongs = true, save = top)
                }
            }
            stopSelf()
        }
    }

    private fun notify(id: Int, title: String, text: String, openSongs: Boolean = false, save: Song? = null) =
        notifyResult(this, id, title, text, openSongs = openSongs, save = save)

    override fun onDestroy() {
        recorder?.let { runCatching { it.stop() }; it.release() }
        recorder = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "songs"
        const val ACTION_STOP = "com.keepsakeai.app.songs.STOP"
        private const val LISTEN_ID = 7301
        const val RESULT_ID = 7302

        /** A song notification; with [save], a Save button that carries the song itself (not "the last result"). */
        fun notifyResult(context: Context, id: Int, title: String, text: String, openSongs: Boolean = false, openMemory: Long? = null, save: Song? = null) {
            if (!com.keepsakeai.app.notify.Notifier.canNotify(context)) return
            channel(context)
            val open = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (openSongs) putExtra(MainActivity.EXTRA_OPEN_OVERLAY, MainActivity.OVERLAY_SONGS)
                openMemory?.let { putExtra(MainActivity.EXTRA_OPEN_MEMORY, it) }
            }
            val b = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_song)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            if (save != null) b.addAction(0, "Save", PendingIntent.getBroadcast(context, save.label.hashCode(),
                SongSaveReceiver.intent(context, save), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            runCatching { context.getSystemService(NotificationManager::class.java).notify(id, b.build()) }
        }

        fun channel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Song search", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Listening for a song and what it was" }
            )
        }

        /** Must be called while trove (or its tile's little launcher) is on screen: Android only lets the mic start then. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, SongListenService::class.java))
        }
    }
}

/** The last guesses, so the notification's Save and the song screen can use them. */
object SongStore {
    private const val PREFS = "song_search"
    fun saveLast(context: Context, songs: List<Song>) {
        val arr = org.json.JSONArray(songs.map { s ->
            org.json.JSONObject().put("title", s.title).put("artist", s.artist).put("album", s.album).put("year", s.year)
                .put("language", s.language).put("why", s.why)
        })
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("last", arr.toString())
            .putLong("at", System.currentTimeMillis()).apply()
    }
    fun last(context: Context): List<Song> = SongFind.parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("last", null))
    fun lastAt(context: Context): Long = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("at", 0L)
}
