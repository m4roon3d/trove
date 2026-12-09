package com.keepsakeai.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.keepsakeai.app.capture.PlaceMedia
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts

/** The note typed when this was shared, if any. */
fun shareNoteOf(raw: String): String? =
    raw.substringAfter("\n\nMy note: ", "").substringBefore("\n\n").trim().ifBlank { null }

/** "your note": what you said when you shared it. */
@Composable
fun ShareNoteCard(m: MemoryEntity) {
    val note = remember(m.rawContent) { shareNoteOf(m.rawContent) } ?: return
    val c = LocalFlow.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Flow.Indigo.copy(alpha = 0.10f)).padding(Gap.m),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(3.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(Flow.Indigo))
        Spacer(Modifier.width(Gap.m))
        Column {
            Text("your note", fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = c.muted)
            Text(note, fontSize = Ts.body, fontStyle = FontStyle.Italic, color = c.text)
        }
    }
}

/** Video tours of the place, and a way to fetch photos and videos for a link card that has none yet. */
@Composable
fun PlaceVideos(viewModel: MindSpaceViewModel, m: MemoryEntity) {
    val context = LocalContext.current
    val c = LocalFlow.current
    val tick by viewModel.placeMediaTick.collectAsState()
    val busy by viewModel.placeMediaBusy.collectAsState()
    val videos = remember(m.id, tick) { PlaceMedia.videos(context, m.id) }
    val hasPhotos = m.photoUrisCsv.isNotBlank()

    if (videos.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Gap.s)) {
        Text("videos", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.muted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            items(videos) { v ->
                Column(
                    Modifier.width(220.dp).clip(RoundedCornerShape(18.dp)).clickable {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.url))) }
                    }
                ) {
                    Box(Modifier.fillMaxWidth().height(124.dp).clip(RoundedCornerShape(18.dp)).background(c.glass), contentAlignment = Alignment.Center) {
                        if (v.thumb != null) AsyncImage(
                            model = v.thumb, contentDescription = v.title, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(124.dp)
                        )
                        Box(Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    v.title?.let {
                        Text(it, fontSize = Ts.meta, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Gap.xs))
                    }
                }
            }
        }
    }
    // An older link card, or one saved without them: fetch on request.
    else if (m.sourceUrl != null && !hasPhotos && PlaceMedia.looksLikePlace(m.sourceUrl, "${m.title} ${m.aiSummary}")) {
        GlassButton(
            if (busy == m.id) "finding photos & videos…" else "add photos & videos",
            onClick = { viewModel.addPlaceMedia(m.id) }, icon = Icons.Rounded.PhotoLibrary, enabled = busy != m.id
        )
    }
}
