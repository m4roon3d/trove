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
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Museum
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.TempleHindu
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import android.content.Context
import android.content.Intent
import android.net.Uri
import coil.request.ImageRequest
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
        "to try" in tags -> when (tags.split(",").map { it.trim() }.firstOrNull { it in com.keepsakeai.app.places.BucketList.KINDS }) {
            "food" -> Icons.Rounded.Restaurant
            "cafe" -> Icons.Rounded.LocalCafe
            "bar" -> Icons.Rounded.LocalBar
            "theatre", "comedy" -> Icons.Rounded.TheaterComedy
            "music" -> Icons.Rounded.MusicNote
            "museum" -> Icons.Rounded.Museum
            "outdoors" -> Icons.Rounded.Park
            "shopping" -> Icons.Rounded.ShoppingBag
            "activity" -> Icons.Rounded.SportsEsports
            "wellness" -> Icons.Rounded.Spa
            "temple" -> Icons.Rounded.TempleHindu
            else -> Icons.Rounded.Place
        }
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
    val photos = remember(m.photoUrisCsv) { m.photoUrisCsv.split(",").map { it.trim() }.filter { it.isNotBlank() } }
    val own = photos.firstOrNull()
    val subject = remember(m.rawContent) { if (own == null) CoverPhotos.subject(m) else null }
    val web by produceState<String?>(null, subject) { value = subject?.let { CoverPhotos.photoFor(context, it) } }
    var webFailed by remember(web) { mutableStateOf(false) }
    val shape = RoundedCornerShape(corner)
    val webHeight = if (photoHeight > 200.dp) 200.dp else photoHeight
    val song = remember(m.rawContent, m.tagsCsv) { if (own == null) com.keepsakeai.app.songs.SongCovers.songOf(m) else null }
    when {
        // Songs: the album art (or a drawn sleeve), square on the card page, a wide crop in lists.
        song != null && drawnHeight == null -> Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SongArt(song, Modifier.size(240.dp), corner = corner, showTitle = true)
        }
        song != null -> SongArt(song, modifier.fillMaxWidth().height(if (photoHeight > 160.dp) 160.dp else photoHeight), corner = corner)
        own != null && photos.size > 1 && drawnHeight == null -> LazyRow(
            // The memory page: swipe through the whole album.
            modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(photos) { p ->
                AsyncImage(
                    model = p, contentDescription = m.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(280.dp).height(if (photoHeight > 300.dp) 300.dp else photoHeight).clip(shape)
                )
            }
        }
        own != null -> Box(modifier.fillMaxWidth()) {
            AsyncImage(
                model = own, contentDescription = m.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = photoHeight).clip(shape)
            )
            if (photos.size > 1) Text(
                "+${photos.size - 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        web != null && !webFailed -> Box(modifier.fillMaxWidth().height(webHeight).clip(shape).background(Brush.linearGradient(listOf(accent.first, accent.second)))) {
            AsyncImage(
                model = wikiImage(context, web!!), contentDescription = subject, contentScale = ContentScale.Crop,
                onError = { webFailed = true }, modifier = Modifier.fillMaxWidth().height(webHeight)
            )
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

/** A Wikimedia image request that says who's asking; Wikimedia blocks anonymous downloads. */
fun wikiImage(context: Context, url: String): ImageRequest =
    ImageRequest.Builder(context).data(url).setHeader("User-Agent", CoverPhotos.USER_AGENT).crossfade(true).build()

/** "Places to see" on a trip card: Wikipedia photos of the plan's don't-miss spots. Tap one to open it in Google Maps. */
@Composable
fun TripPlacePhotos(m: MemoryEntity, textColor: Color, mutedColor: Color) {
    val context = LocalContext.current
    val spots = remember(m.rawContent) { CoverPhotos.tripSpots(m) }
    val dest = remember(m.rawContent) { CoverPhotos.subject(m).orEmpty() }
    if (spots.isEmpty()) return
    val photos by produceState(emptyList<Pair<CoverPhotos.Spot, String>>(), spots) {
        value = spots.mapNotNull { sp -> CoverPhotos.photoFor(context, sp.name, dest)?.let { sp to it } }.distinctBy { it.second }
    }
    if (photos.isEmpty()) return
    Column {
        Text("PLACES TO SEE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = mutedColor, modifier = Modifier.padding(bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(photos, key = { it.first.name }) { (spot, url) ->
                PlacePhoto(context, spot, url, textColor)
            }
        }
        Text("photos: Wikipedia", fontSize = 9.sp, color = mutedColor, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun PlacePhoto(context: Context, spot: CoverPhotos.Spot, url: String, textColor: Color) {
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) return
    Column(
        Modifier.width(150.dp).clickable {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spot.mapsUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    ) {
        AsyncImage(
            model = wikiImage(context, url), contentDescription = spot.name, contentScale = ContentScale.Crop,
            onError = { failed = true }, modifier = Modifier.width(150.dp).height(100.dp).clip(RoundedCornerShape(16.dp))
        )
        Text(spot.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}
