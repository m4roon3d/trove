package com.keepsakeai.app.songs

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.keepsakeai.app.MainActivity

/** Quick Settings → "Identify song": listens without opening trove. */
class SongTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val i = Intent(this, SongListenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(i)
        }
    }
}

/**
 * An invisible screen that exists only so the microphone may start (Android allows it while an app is on screen),
 * then gets out of the way. Without the mic permission yet, it opens trove's song screen to ask.
 */
class SongListenActivity : Activity() {
    private var started = false

    // Started in onResume, when this screen is truly in front: Android 14+ only lets the mic start then.
    override fun onResume() {
        super.onResume()
        if (started) return
        started = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            runCatching { SongListenService.start(this) }
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_OPEN_OVERLAY, MainActivity.OVERLAY_SONGS))
        }
        finish()
    }
}
