package com.keepsakeai.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.keepsakeai.app.songs.Song
import com.keepsakeai.app.songs.SongCovers

/** A song's album art when it can be found; otherwise a drawn record sleeve in colours picked from the title. */
@Composable
fun SongArt(song: Song, modifier: Modifier = Modifier, corner: Dp = 14.dp, showTitle: Boolean = false, lookUp: Boolean = true) {
    val context = LocalContext.current
    val url by produceState<String?>(null, song.title, song.artist) { value = if (lookUp) runCatching { SongCovers.coverFor(context, song) }.getOrNull() else null }
    var failed by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(corner))) {
        DrawnSleeve(song, Modifier.fillMaxSize(), showTitle)
        if (url != null && !failed) AsyncImage(
            model = wikiImage(context, url!!), contentDescription = song.title, contentScale = ContentScale.Crop,
            onError = { failed = true }, modifier = Modifier.fillMaxSize()
        )
    }
}

/** Sleeve colours: two from a warm-to-cool set, chosen by the title so a song always looks the same. */
internal fun sleeveColours(title: String): Pair<Color, Color> {
    val sets = listOf(
        Color(0xFFE76F51) to Color(0xFFF4A261), Color(0xFF6D28D9) to Color(0xFFEC4899), Color(0xFF0F766E) to Color(0xFF22D3EE),
        Color(0xFF1E3A8A) to Color(0xFF60A5FA), Color(0xFFB45309) to Color(0xFFFACC15), Color(0xFF9F1239) to Color(0xFFFB7185),
        Color(0xFF14532D) to Color(0xFF84CC16), Color(0xFF312E81) to Color(0xFFA78BFA),
    )
    return sets[Math.floorMod(title.lowercase().hashCode(), sets.size)]
}

@Composable
private fun DrawnSleeve(song: Song, modifier: Modifier, showTitle: Boolean) {
    val (a, b) = remember(song.title) { sleeveColours(song.title) }
    Box(modifier.background(Brush.linearGradient(listOf(a, b)))) {
        // A record peeking out: grooves, and a label in the sleeve's own colour.
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.42f
            val c = Offset(size.width * 0.62f, size.height * 0.5f)
            drawCircle(Color(0xFF111111), r, c)
            for (i in 1..5) drawCircle(Color.White.copy(alpha = 0.06f), r * (0.45f + i * 0.1f), c, style = Stroke(width = 1.2f))
            drawCircle(a, r * 0.3f, c)
            drawCircle(Color.White.copy(alpha = 0.85f), r * 0.05f, c)
            // A sheen across the record.
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), center = c - Offset(r * 0.4f, r * 0.4f), radius = r), r, c)
        }
        val initials = song.title.split(Regex("\\s+")).filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
        Text(
            if (showTitle) song.title else initials, color = Color.White, fontWeight = FontWeight.Bold,
            fontSize = if (showTitle) 18.sp else 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(if (showTitle) Alignment.BottomStart else Alignment.TopStart).padding(10.dp)
        )
        if (showTitle && song.language.isNotBlank()) Text(
            song.language.uppercase(), color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
        )
    }
}
