package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.MainActivity
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.notify.Notifier
import com.keepsakeai.app.songs.Playlist
import com.keepsakeai.app.songs.PlaylistPicks
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** Once a day, early evening: fresh playlists for the songs you've saved, as a notification and in the song screen. */
class PlaylistWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MindSpaceApp
        val picks = runCatching { refresh(app) }.getOrNull() ?: return Result.success()
        if (picks.isNotEmpty()) {
            val names = picks.take(2).joinToString(" · ") { "${it.name} (${it.service})" }
            val fresh = picks.count { it.isNew }
            Notifier.show(app, Notifier.REVIEW, 7401, "${picks.size} playlists for you" + if (fresh > 0) " · $fresh new" else "",
                names, openOverlay = MainActivity.OVERLAY_SONGS)
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "playlist_picks"
        private val AT: LocalTime = LocalTime.of(18, 30)

        /** Asks Gemini for today's picks from your saved songs and keeps them. Null when there's nothing to go on. */
        suspend fun refresh(app: MindSpaceApp): List<Playlist>? {
            if (app.apiKeyStore.geminiKey.isBlank()) return null
            val taste = PlaylistPicks.tasteLines(app.database.dao().getAllMemories())
            if (taste.size < PlaylistPicks.MIN_SONGS) return null
            val seen = PlaylistPicks.seen(app)
            val avoid = PlaylistPicks.picks(app).map { "${it.name} (${it.service})" }
            val picks = PlaylistPicks.parse(app.mindPilotClient.playlistPicks(taste, avoid), seen)
            if (picks.isNotEmpty()) PlaylistPicks.save(app, picks)
            return picks
        }

        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            val next = now.toLocalDate().atTime(AT).let { if (it.isAfter(now)) it else it.plusDays(1) }
            val req = PeriodicWorkRequestBuilder<PlaylistWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
