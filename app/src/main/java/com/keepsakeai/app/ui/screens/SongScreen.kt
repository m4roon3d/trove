package com.keepsakeai.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.keepsakeai.app.songs.Song
import com.keepsakeai.app.songs.SongFind
import com.keepsakeai.app.songs.SongListenService
import com.keepsakeai.app.songs.Songs
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.FlowHeader
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.GlassField
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.components.LogoMark
import com.keepsakeai.app.ui.components.MarkGlyph
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.components.SectionLabel
import com.keepsakeai.app.ui.theme.Display
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import kotlinx.coroutines.delay
import java.io.File

/** Find a song: describe it, let trove listen (up to 30 s), hum it, or search the songs you've kept. */
@Composable
fun SongScreen(viewModel: MindSpaceViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val state by viewModel.songState.collectAsState()
    val results by viewModel.songResults.collectAsState()
    val memories by viewModel.allMemories.collectAsState()
    var query by remember { mutableStateOf("") }
    var humming by remember { mutableStateOf(false) }

    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    var startedAt by remember { mutableStateOf(0L) }
    var hasMic by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var pending by remember { mutableStateOf<String?>(null) } // what to do once the mic is allowed
    val listening = recorder != null

    LaunchedEffect(Unit) { viewModel.loadLastSongs() }

    fun startHere() {
        val f = Songs.clipFile(context)
        runCatching { Songs.recorder(context, f).also { it.start() } }.onSuccess { recorder = it; file = f; seconds = 0; startedAt = System.currentTimeMillis() }
    }
    fun stopHere(identify: Boolean) {
        val r = recorder ?: return
        recorder = null
        runCatching { r.stop() }
        r.release()
        val f = file ?: return
        if (identify) viewModel.identifySongClip(f, humming) else f.delete()
    }
    fun startBackground() {
        runCatching { SongListenService.start(context) }
        viewModel.statusMessage.value = "Listening for ${Songs.MAX_SECONDS} s: switch apps if you like, the answer comes as a notification"
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasMic = ok
        if (ok) when (pending) { "here" -> startHere(); "background" -> startBackground() }
        pending = null
    }
    fun withMic(what: String, go: () -> Unit) { if (hasMic) go() else { pending = what; micLauncher.launch(Manifest.permission.RECORD_AUDIO) } }

    LaunchedEffect(listening) {
        while (recorder != null) {
            delay(250)
            seconds = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
            if (seconds >= Songs.MAX_SECONDS) stopHere(identify = true)
        }
    }
    DisposableEffect(Unit) { onDispose { recorder?.let { runCatching { it.stop() }; it.release() }; recorder = null } }

    val mine = remember(memories, query) { SongFind.own(memories, query).take(if (query.isBlank()) 8 else 20) }

    LazyColumn(modifier, contentPadding = PaddingValues(Gap.l), verticalArrangement = Arrangement.spacedBy(Gap.m)) {
        item {
            FlowHeader(eyebrow = "describe it, play it or hum it", title = "find a ", gradientSuffix = "song", joinSuffix = true,
                leading = { LogoMark(size = 46.dp, glyph = MarkGlyph.ORBIT) }) {
                GlassButton("close", onClick = { stopHere(false); onClose() }, icon = Icons.Rounded.Close)
            }
        }
        // 1. Words
        item {
            GlassField(query, { query = it }, "A line you remember, the tune, film, singer or scene…", leadingIcon = Icons.Rounded.Search, singleLine = false, minLines = 2)
            Spacer(Modifier.height(Gap.s))
            GradientButton("find it", onClick = { viewModel.findSongByWords(query) }, enabled = query.isNotBlank() && state != "searching", modifier = Modifier.fillMaxWidth())
        }
        // 2 & 3. Listen or hum
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(Flow.auroraSweep)
                            .clickable { if (listening) stopHere(identify = true) else withMic("here") { startHere() } },
                        contentAlignment = Alignment.Center
                    ) { Icon(if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic, if (listening) "Stop" else "Listen", tint = Color.White, modifier = Modifier.size(30.dp)) }
                    Spacer(Modifier.size(Gap.m))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (listening) "listening… ${seconds}s of ${Songs.MAX_SECONDS}" else if (humming) "hum or sing it" else "what's playing?",
                            fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text
                        )
                        Text(
                            if (listening) "tap to stop early and identify" else if (humming) "10 to 30 seconds of the tune; words help if you know any"
                            else "hold the phone near the music, up to 30 seconds",
                            fontSize = Ts.meta, color = c.muted
                        )
                    }
                }
                Spacer(Modifier.height(Gap.s))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                    Pill("music playing", !humming, { if (!listening) humming = false })
                    Pill("I'll hum it", humming, { if (!listening) humming = true })
                    if (!humming && !listening) Pill("listen in background", false, { withMic("background") { startBackground() } })
                }
            }
        }
        when {
            state == "searching" -> item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Flow.Indigo)
                    Spacer(Modifier.size(Gap.s))
                    Text("searching…", fontSize = Ts.body, color = c.muted)
                }
            }
            state.startsWith("none:") -> item { Text(state.removePrefix("none:"), fontSize = Ts.body, color = c.muted) }
        }
        if (results.isNotEmpty()) {
            item { SectionLabel(if (results.size == 1) "best match" else "best guesses") }
            items(results, key = { "r_" + it.label }) { s -> SongResult(viewModel, s, context) }
        }
        // Daily playlists from your saved songs
        item { PlaylistSection(viewModel, songCount = memories.count { SongFind.isSong(it) }) }
        // 4. Yours
        if (mine.isNotEmpty()) {
            item { SectionLabel(if (query.isBlank()) "your songs" else "in your songs") }
            items(mine, key = { "m_${it.id}" }) { m ->
                GlassCard(Modifier.fillMaxWidth(), onClick = { viewModel.openMemory(m.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val song = remember(m.rawContent) { com.keepsakeai.app.songs.SongCovers.songOf(m) }
                        if (song != null) {
                            com.keepsakeai.app.ui.components.SongArt(song, Modifier.size(52.dp), corner = 10.dp)
                            Spacer(Modifier.size(Gap.m))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(m.title, fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1)
                            Text(m.aiSummary.replace("\n", " "), fontSize = Ts.meta, color = c.muted, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongResult(viewModel: MindSpaceViewModel, s: Song, context: android.content.Context) {
    val c = LocalFlow.current
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.keepsakeai.app.ui.components.SongArt(s, Modifier.size(72.dp))
            Spacer(Modifier.size(Gap.m))
            Column(Modifier.weight(1f)) {
                Text(s.title, fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                val line = listOf(s.artist, s.album, s.year, s.language).filter { it.isNotBlank() }.joinToString(" · ")
                if (line.isNotBlank()) Text(line, fontSize = Ts.meta, color = c.soft)
            }
        }
        if (s.why.isNotBlank()) Text(s.why, fontSize = Ts.meta, color = c.muted, modifier = Modifier.padding(top = Gap.s))
        Spacer(Modifier.height(Gap.s))
        GradientButton("save to listen", onClick = { viewModel.saveSong(s) }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(Gap.s))
        MusicLinks(SongFind.links(s))
    }
}

/** "Playlists for you": refreshed every evening from the songs you've saved, or now with refresh. */
@Composable
private fun PlaylistSection(viewModel: MindSpaceViewModel, songCount: Int) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val picks by viewModel.playlists.collectAsState()
    val loading by viewModel.playlistsLoading.collectAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("playlists for you", Modifier.weight(1f))
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Flow.Indigo)
            else if (songCount >= com.keepsakeai.app.songs.PlaylistPicks.MIN_SONGS) Pill("refresh", false, { viewModel.refreshPlaylists() })
        }
        Spacer(Modifier.height(Gap.s))
        if (picks.isEmpty()) {
            Text(
                if (songCount < com.keepsakeai.app.songs.PlaylistPicks.MIN_SONGS) "Save a couple of songs and trove will suggest playlists every evening."
                else "Tap refresh, or wait for this evening's picks.",
                fontSize = Ts.meta, color = c.muted
            )
        }
        picks.forEach { p ->
            GlassCard(Modifier.fillMaxWidth().padding(bottom = Gap.s), onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url))) } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, fontFamily = Display, fontSize = Ts.body, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.weight(1f), maxLines = 2)
                    if (p.isNew) Text("new", fontSize = Ts.caption, fontWeight = FontWeight.Bold, color = Color.White,
                        modifier = Modifier.clip(CircleShape).background(Flow.primaryGradient).padding(horizontal = 8.dp, vertical = 2.dp))
                }
                if (p.why.isNotBlank()) Text(p.why, fontSize = Ts.meta, color = c.muted, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(Gap.s))
                MusicLinks(listOf(p.service to p.url))
            }
        }
    }
}

/** Spotify, YouTube Music, JioSaavn, Apple Music: each with its app's own icon when it's on the phone. */
@Composable
fun MusicLinks(links: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val context = LocalContext.current
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
        links.forEach { (name, url) ->
            val icon = remember(name) { appIcon(context, SongFind.APPS[name]) }
            Row(
                Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(c.text.copy(alpha = 0.07f))
                    .clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(26.dp).clip(CircleShape))
                else Box(Modifier.size(26.dp).clip(CircleShape).background(Flow.primaryGradient), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.size(8.dp))
                Text(name, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text)
            }
        }
    }
}

/** The installed app's own launcher icon, or null if it isn't installed. */
private fun appIcon(context: android.content.Context, pkg: String?): androidx.compose.ui.graphics.ImageBitmap? = pkg?.let {
    runCatching {
        val d = context.packageManager.getApplicationIcon(it)
        val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(b)
        d.setBounds(0, 0, 96, 96); d.draw(canvas)
        b.asImageBitmap()
    }.getOrNull()
}
