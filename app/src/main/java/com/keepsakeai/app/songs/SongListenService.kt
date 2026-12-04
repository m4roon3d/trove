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
            ACTION_SAVE -> {
                val i = intent.getIntExtra(EXTRA_INDEX, 0)
                val song = SongStore.last(this).getOrNull(i)
                if (song != null) scope.launch {
                    val id = Songs.save(application as MindSpaceApp, song, "by listening")
                    notify(RESULT_ID, "Saved: ${song.label}", "On your list to listen. Tap to open.", openMemory = id)
                    stopSelf()
                } else stopSelf()
                return START_NOT_STICKY
            }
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
            val songs = when {
                bytes == null || bytes.size < 4000 -> null
                app.apiKeyStore.geminiKey.isBlank() -> { notify(RESULT_ID, "Add your Gemini key", "Song search uses your Gemini key: Settings in trove."); stopSelf(); return@launch }
                else -> kotlinx.coroutines.withContext(Dispatchers.IO) { Songs.identify(app, bytes, humming = false) }
            }
            if (songs.isNullOrEmpty()) {
                notify(RESULT_ID, "Couldn't place that song", "Try closer to the speaker, or describe it in trove's song search.", openSongs = true)
            } else {
                SongStore.saveLast(this@SongListenService, songs)
                val top = songs.first()
                notify(RESULT_ID, top.label, listOf(top.album, top.year).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { "Best guess" } + if (songs.size > 1) " · ${songs.size - 1} more guess${if (songs.size > 2) "es" else ""}" else "",
                    openSongs = true, saveAction = true)
            }
            stopSelf()
        }
    }

    private fun notify(id: Int, title: String, text: String, openSongs: Boolean = false, openMemory: Long? = null, saveAction: Boolean = false) {
        if (!com.keepsakeai.app.notify.Notifier.canNotify(this)) return
        channel(this)
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (openSongs) putExtra(MainActivity.EXTRA_OPEN_OVERLAY, MainActivity.OVERLAY_SONGS)
            openMemory?.let { putExtra(MainActivity.EXTRA_OPEN_MEMORY, it) }
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_song)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(this, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        if (saveAction) b.addAction(0, "Save", PendingIntent.getService(this, 2,
            Intent(this, SongListenService::class.java).setAction(ACTION_SAVE).putExtra(EXTRA_INDEX, 0),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        runCatching { getSystemService(NotificationManager::class.java).notify(id, b.build()) }
    }

    override fun onDestroy() {
        recorder?.let { runCatching { it.stop() }; it.release() }
        recorder = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "songs"
        const val ACTION_STOP = "com.keepsakeai.app.songs.STOP"
        const val ACTION_SAVE = "com.keepsakeai.app.songs.SAVE"
        const val EXTRA_INDEX = "index"
        private const val LISTEN_ID = 7301
        private const val RESULT_ID = 7302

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
