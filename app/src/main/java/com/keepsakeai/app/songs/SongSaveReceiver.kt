package com.keepsakeai.app.songs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.keepsakeai.app.MindSpaceApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The notification's Save. A broadcast, not a service: Android always delivers it, even when phone makers' battery
 * savers stop apps starting services from the background. The song rides in the intent, so it's always the one shown.
 */
class SongSaveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val song = Song(
            intent.getStringExtra("title") ?: return,
            intent.getStringExtra("artist").orEmpty(), intent.getStringExtra("album").orEmpty(),
            intent.getStringExtra("year").orEmpty(), intent.getStringExtra("language").orEmpty(),
        )
        val app = context.applicationContext as MindSpaceApp
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val id = Songs.save(app, song, "by listening")
                SongListenService.notifyResult(app, SongListenService.RESULT_ID, "Saved: ${song.label}", "On your list to listen. Tap to open.", openMemory = id)
            } catch (_: Exception) {
                SongListenService.notifyResult(app, SongListenService.RESULT_ID, "Couldn't save ${song.title}", "Open trove's song search to save it.", openSongs = true)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun intent(context: Context, s: Song): Intent = Intent(context, SongSaveReceiver::class.java)
            .putExtra("title", s.title).putExtra("artist", s.artist).putExtra("album", s.album)
            .putExtra("year", s.year).putExtra("language", s.language)
    }
}
