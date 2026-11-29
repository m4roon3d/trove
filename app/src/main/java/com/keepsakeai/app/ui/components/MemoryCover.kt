package com.keepsakeai.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.data.local.MemoryEntity

/** Icon drawn on a card's cover, by what the card is. */
fun coverIcon(m: MemoryEntity): ImageVector {
    val tags = m.tagsCsv.lowercase()
    return when {
        "trip" in tags -> Icons.Rounded.Luggage
        "to try" in tags -> Icons.Rounded.Place
        else -> when (m.collectionName) {
            "Travel" -> Icons.Rounded.Flight
            "Study Notes" -> Icons.Rounded.School
            "Events" -> Icons.Rounded.Celebration
            "Personal Projects" -> Icons.Rounded.Lightbulb
            "Receipts" -> Icons.Rounded.ReceiptLong
            "Watch Later" -> Icons.Rounded.Movie
            "Journal" -> Icons.Rounded.AutoStories
            else -> Icons.Rounded.Bookmark
        }
    }
}

/**
 * A card's cover: your own photo, else a Wikipedia photo for trips and places, else drawn art in the card's colours.
 * [drawnHeight] null skips drawn art (the detail screen has its own accent bar).
 */
@Composable
fun MemoryCover(m: MemoryEntity, accent: Pair<Color, Color>, photoHeight: Dp, drawnHeight: Dp?, corner: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val own = remember(m.photoUrisCsv) { m.photoUrisCsv.split(",").firstOrNull { it.isNotBlank() } }
    val subject = remember(m.rawContent) { if (own == null) CoverPhotos.subject(m) else null }
    val web by produceState<String?>(null, subject) { value = subject?.let { CoverPhotos.photoFor(context, it) } }
    val shape = RoundedCornerShape(corner)
    val webHeight = if (photoHeight > 200.dp) 200.dp else photoHeight
    when {
        own != null -> AsyncImage(
            model = own, contentDescription = m.title, contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxWidth().heightIn(max = photoHeight).clip(shape)
        )
        web != null -> Box(modifier.fillMaxWidth().height(webHeight).clip(shape).background(Brush.linearGradient(listOf(accent.first, accent.second)))) {
            AsyncImage(model = web, contentDescription = subject, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(webHeight))
            Text(
                "Wikipedia", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        drawnHeight != null -> Box(
            modifier.fillMaxWidth().height(drawnHeight).clip(shape)
                .background(Brush.linearGradient(listOf(accent.first.copy(alpha = 0.85f), accent.second.copy(alpha = 0.55f))))
        ) {
            // Soft bubbles, placed by the card's id so each card looks a little different.
            val seed = (m.id % 7).toInt()
            Box(Modifier.size(70.dp).offset(x = (12 + seed * 9).dp, y = (-26).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)))
            Box(Modifier.size(34.dp).align(Alignment.BottomEnd).offset(x = (-(18 + seed * 4)).dp, y = 10.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
            Icon(coverIcon(m), null, tint = Color.White, modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp).size(26.dp))
        }
    }
}
