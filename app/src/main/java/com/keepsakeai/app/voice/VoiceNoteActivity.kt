package com.keepsakeai.app.voice

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.capture.CapturePipeline
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.MindSpaceTheme
import com.keepsakeai.app.ui.theme.Ts
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * A voice note from anywhere (Quick Settings tile, widget, app icon long-press): a small sheet over what you were
 * doing that starts listening at once. Done → Gemini transcribes it in the background and it's kept like any note,
 * so to-dos, dates, people and intents are picked up. Up to 3 minutes.
 */
class VoiceNoteActivity : ComponentActivity() {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    private val mic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) start() else finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MindSpaceApp
        if (app.apiKeyStore.geminiKey.isBlank()) {
            Toast.makeText(this, "Add your Gemini key in trove's Settings to keep voice notes", Toast.LENGTH_LONG).show()
            finish(); return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else mic.launch(Manifest.permission.RECORD_AUDIO)
        setContent {
            MindSpaceTheme {
                var seconds by androidx.compose.runtime.remember { mutableIntStateOf(0) }
                var level by androidx.compose.runtime.remember { mutableFloatStateOf(0f) }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(100)
                        val r = recorder ?: continue
                        level = (runCatching { r.maxAmplitude }.getOrDefault(0) / 12000f).coerceIn(0f, 1f)
                        seconds = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                        if (seconds >= VoiceNote.MAX_SECONDS) stop(keep = true)
                    }
                }
                val c = LocalFlow.current
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable { stop(keep = false) }, contentAlignment = Alignment.BottomCenter) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(c.base)
                            .clickable(enabled = false) {}.navigationBarsPadding().padding(Gap.l),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("listening…", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                        Text(VoiceNote.clock(seconds) + " · tap done when you've said it", fontSize = Ts.meta, color = c.muted)
                        Spacer(Modifier.height(Gap.l))
                        Box(Modifier.size(96.dp).scale(1f + level * 0.35f).clip(CircleShape).background(Flow.auroraSweep))
                        Spacer(Modifier.height(Gap.l))
                        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                            GlassButton("cancel", onClick = { stop(keep = false) })
                            GradientButton("done", onClick = { stop(keep = true) }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    private fun start() {
        if (recorder != null) return
        val f = File(File(cacheDir, "voice").apply { mkdirs() }, "v_${System.currentTimeMillis()}.m4a")
        runCatching {
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(32000)
            r.setAudioEncodingBitRate(48000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            r
        }.onSuccess { recorder = it; file = f; startedAt = System.currentTimeMillis() }
            .onFailure { Toast.makeText(this, "Couldn't use the microphone", Toast.LENGTH_SHORT).show(); finish() }
    }

    private fun stop(keep: Boolean) {
        val r = recorder
        recorder = null
        if (r != null) { runCatching { r.stop() }; r.release() }
        val f = file
        file = null
        if (keep && f != null) keepInBackground(f) else f?.delete()
        finish()
    }

    private fun keepInBackground(f: File) {
        val app = application as MindSpaceApp
        Toast.makeText(this, "Keeping your voice note…", Toast.LENGTH_SHORT).show()
        app.appScope.launch {
            try {
                val bytes = runCatching { f.readBytes() }.getOrNull()
                if (bytes == null || bytes.size < 2000) return@launch
                val text = app.mindPilotClient.transcribeAudio(bytes)?.takeIf { it.isNotBlank() } ?: return@launch
                CapturePipeline(app).save(VoiceNote.text(text), CaptureSource.VOICE_MEMO)
                runCatching { com.keepsakeai.app.widget.TroveWidgets.updateAll(app) }
            } finally {
                f.delete()
            }
        }
    }

    override fun onDestroy() {
        recorder?.let { runCatching { it.stop() }; it.release() }
        recorder = null
        super.onDestroy()
    }
}

object VoiceNote {
    const val MAX_SECONDS = 180

    fun clock(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

    /** What's kept: the words, with a line saying it was spoken. */
    fun text(transcript: String, at: java.util.Date = java.util.Date()): String =
        "Voice note · " + java.text.SimpleDateFormat("EEE d MMM, h:mm a", java.util.Locale.ENGLISH).format(at) + "\n\n" + transcript.trim()
}
