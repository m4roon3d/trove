package com.keepsakeai.app.ui.screens

import com.keepsakeai.app.ui.components.simpleMarkdown
import com.keepsakeai.app.ui.theme.Ts
import com.keepsakeai.app.ui.theme.Gap
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.GlassField
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.components.SectionLabel
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.LocalFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val collectionsList = listOf("Journal", "Travel", "Study Notes", "Events", "Personal Projects", "Receipts", "Watch Later", "General")

private fun sourceLabel(m: MemoryEntity) = when (m.source.name) {
    "SHARE_SHEET" -> "shared from an app"
    "LINK_CAPTURE" -> "shared link"
    "CAMERA_SCAN" -> "lens photo"
    "SCREENSHOT_OCR" -> "screen snap"
    "VOICE_MEMO" -> "voice note"
    "UPI_MESSAGE" -> "UPI payment"
    "EMAIL" -> "from your email"
    else -> "typed note"
}

/** A single memory: everything about it, editable, with related memories by meaning. */
@Composable
fun MemoryDetailScreen(viewModel: MindSpaceViewModel, id: Long, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val memory by remember(id) { viewModel.observeMemory(id) }.collectAsState(initial = null)
    var related by remember(id) { mutableStateOf<List<MemoryEntity>>(emptyList()) }
    var editing by remember(id) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var title by remember(id) { mutableStateOf("") }
    var summary by remember(id) { mutableStateOf("") }
    var body by remember(id) { mutableStateOf("") }

    var placeDialog by remember(id) { mutableStateOf(false) }
    var placeName by remember(id) { mutableStateOf("") }

    val m = memory
    LaunchedEffect(m?.id, m?.title) { if (m != null) related = viewModel.relatedTo(m) }
    val explored = remember(m?.rawContent) { m?.let { com.keepsakeai.app.explore.Explorations.split(it.rawContent) } }
    val refreshing by viewModel.refreshingSummary.collectAsState()
    LaunchedEffect(id) { viewModel.markViewed(id) }
    if (m == null) return
    if (placeDialog) {
        AlertDialog(
            onDismissRequest = { placeDialog = false },
            title = { Text("Where was this?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Gap.s)) {
                    GlassField(placeName, { placeName = it }, "Place name, e.g. Inya, JP Nagar", Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.setPlace(m, placeName); placeDialog = false }, enabled = placeName.trim().length >= 2) { Text("Save") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { placeDialog = false }) { Text("Cancel") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("delete this memory?") },
            text = { Text(m.title) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteMemory(m); confirmDelete = false; onClose() }) {
                    Text("delete", color = Flow.Rose, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("cancel") } }
        )
    }

    val (a1, a2) = collectionAccent(m.collectionName)

    var confettiKey by remember(id) { mutableStateOf(0) }
    Box(modifier) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Gap.l), verticalArrangement = Arrangement.spacedBy(Gap.m)) {
        // Top bar
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(c.glass).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ArrowBack, "Back", tint = c.text)
                }
                Spacer(Modifier.weight(1f))
                if (!editing) {
                    IconPill(Icons.Rounded.Edit, "edit") {
                        title = m.title; summary = m.aiSummary; body = explored?.first ?: m.rawContent; editing = true
                    }
                    Spacer(Modifier.width(Gap.s))
                    Box {
                        var shareMenu by remember { mutableStateOf(false) }
                        val shareScope = rememberCoroutineScope()
                        IconPill(Icons.Rounded.IosShare, "share") { shareMenu = true }
                        DropdownMenu(expanded = shareMenu, onDismissRequest = { shareMenu = false }) {
                            DropdownMenuItem({ Text("as a picture") }, {
                                shareMenu = false
                                shareScope.launch { runCatching { com.keepsakeai.app.share.SharePicture.share(context, m) } }
                            })
                            DropdownMenuItem({ Text("as text") }, {
                                shareMenu = false
                                val text = "${m.title}\n\n${m.aiSummary}" + (m.sourceUrl?.let { "\n\n$it" } ?: "")
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share memory"))
                            })
                        }
                    }
                    Spacer(Modifier.width(Gap.s))
                    IconPill(Icons.Rounded.DeleteOutline, "delete", tint = Flow.Rose) { confirmDelete = true }
                }
            }
        }

        item {
            com.keepsakeai.app.ui.components.MemoryCover(m, a1 to a2, photoHeight = 340.dp, drawnHeight = null, corner = 26.dp)
        }
        item { com.keepsakeai.app.ui.components.TripPlacePhotos(m, c.text, c.muted) }
        // What you said when you shared it, and the place's video tours.
        item { com.keepsakeai.app.ui.components.ShareNoteCard(m) }
        item { com.keepsakeai.app.ui.components.PlaceVideos(viewModel, m) }

        // Title, collection, thread, date
        item {
            Column {
                Box(Modifier.width(48.dp).height(5.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(a1, a2))))
                Spacer(Modifier.height(Gap.m))
                if (editing) {
                    GlassField(title, { title = it }, "Title", Modifier.fillMaxWidth())
                } else {
                    Text(m.title, style = MaterialTheme.typography.headlineSmall, color = c.text)
                }
                Spacer(Modifier.height(Gap.s))
                val date = SimpleDateFormat("EEE d MMM yyyy, h:mm a", Locale.ENGLISH).format(Date(m.createdAt)).lowercase()
                Text("$date · ${sourceLabel(m)}", fontSize = Ts.meta, color = c.muted)
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                items(collectionsList) { col ->
                    Pill(col.lowercase(), m.collectionName == col, {
                        if (m.collectionName != col) viewModel.updateMemory(m.copy(collectionName = col))
                    })
                }
            }
        }
        if (m.threadKey.isNotBlank() && m.threadKey != m.collectionName && m.threadKey != "General") {
            item {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Flow.Indigo.copy(alpha = 0.12f))
                        .clickable { viewModel.pilotDraft.value = "Summarise everything I've saved about \"${m.threadKey}\" and suggest what I should do next."; viewModel.closeAllMemories() }
                        .padding(horizontal = Gap.m, vertical = Gap.s),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("thread · ${m.threadKey}", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo)
                }
            }
        }

        // Summary + full content
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SectionLabel("summary")
                Spacer(Modifier.height(Gap.s))
                if (editing) GlassField(summary, { summary = it }, "Summary", Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                else Text(m.aiSummary, style = MaterialTheme.typography.bodyLarge, color = c.text)
                if (!editing && explored?.second?.isNotEmpty() == true) {
                    Spacer(Modifier.height(Gap.s))
                    val busy = m.id in refreshing
                    Text(
                        if (busy) "refreshing summary…" else "refresh summary with what you explored",
                        fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .clickable(enabled = !busy) { viewModel.refreshSummary(m) }.padding(vertical = Gap.xs)
                    )
                }
                if (m.tagsCsv.isNotBlank()) {
                    Spacer(Modifier.height(Gap.m))
                    Text(m.tagsCsv.split(",").filter { it.isNotBlank() }.joinToString("  ") { "#${it.trim()}" }, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Sky)
                }
            }
        }
        // Where a photo or video was taken: open it on the map.
        Regex("""Location: (-?\d+\.\d+), (-?\d+\.\d+)(?: \(near ([^)]+)\))?""").find(m.rawContent)?.let { loc ->
            val (lat, lng, near) = loc.destructured
            item {
                GlassCard(Modifier.fillMaxWidth(), onClick = {
                    val label = Uri.encode(m.title)
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng($label)"))) }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Place, null, tint = Flow.Pink, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Gap.m))
                        Column(Modifier.weight(1f)) {
                            Text(near.ifBlank { "$lat, $lng" }, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (m.photoUrisCsv.isBlank() && m.source != com.keepsakeai.app.data.local.CaptureSource.CAMERA_SCAN) "where you saved this · open in maps"
                                else "where this was taken · open in maps",
                                fontSize = Ts.meta, color = c.muted
                            )
                        }
                        Text(
                            "directions", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Flow.Indigo.copy(alpha = 0.12f))
                                .clickable { com.keepsakeai.app.maps.Directions.open(context, "$lat,$lng") }
                                .padding(horizontal = Gap.m, vertical = Gap.s)
                        )
                    }
                }
            }
        }
        // Name (or rename) the place: nearby businesses from OpenStreetMap, or type your own. Not for songs.
        val isSong = com.keepsakeai.app.songs.SongFind.isSong(m)
        if (!editing && !isSong) {
            item {
                val named = com.keepsakeai.app.places.PlaceTag.placeOf(m.rawContent) ?: com.keepsakeai.app.places.PlaceTag.plainPlace(m.rawContent)
                Text(
                    if (named == null) "name this place" else "change place",
                    fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Flow.Indigo.copy(alpha = 0.12f))
                        .clickable { placeName = ""; placeDialog = true }
                        .padding(horizontal = Gap.m, vertical = Gap.s)
                )
            }
        }
        m.sourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
            item {
                GlassCard(Modifier.fillMaxWidth(), onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Link, null, tint = Flow.Indigo, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Gap.m))
                        Text(url, fontSize = Ts.meta, color = Flow.Indigo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                SectionLabel("full text")
                Spacer(Modifier.height(Gap.s))
                if (editing) GlassField(body, { body = it }, "Notes", Modifier.fillMaxWidth(), singleLine = false, minLines = 4)
                else {
                    val text = explored?.first ?: m.rawContent
                    // Links show as links (and a song's music links as buttons below).
                    SelectionContainer {
                        Text(
                            com.keepsakeai.app.ui.components.simpleMarkdown(if (isSong) com.keepsakeai.app.songs.SongFind.withoutLinks(text) else text, citeColor = Flow.Indigo),
                            style = MaterialTheme.typography.bodyMedium, color = c.text
                        )
                    }
                    if (isSong) {
                        val links = com.keepsakeai.app.songs.SongFind.linksIn(text)
                        if (links.isNotEmpty()) {
                            Spacer(Modifier.height(Gap.m))
                            SectionLabel("listen on")
                            Spacer(Modifier.height(Gap.s))
                            MusicLinks(links)
                        }
                    }
                }
            }
        }
        val exploredItems = explored?.second.orEmpty()
        if (exploredItems.isNotEmpty()) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("explored with pilot")
                    exploredItems.forEachIndexed { i, e ->
                        var open by remember(m.id, i, e.question) { mutableStateOf(i == exploredItems.lastIndex) }
                        Spacer(Modifier.height(Gap.s))
                        Row(
                            Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable { open = !open }
                                .padding(vertical = Gap.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = Flow.Indigo, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(Gap.s))
                            Column(Modifier.weight(1f)) {
                                Text(e.question, style = MaterialTheme.typography.titleSmall, color = c.text)
                                Text(e.date, fontSize = Ts.meta, color = c.muted)
                            }
                            Text(if (open) "hide" else "show", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo)
                        }
                        if (open) {
                            Spacer(Modifier.height(Gap.xs))
                            SelectionContainer { Text(simpleMarkdown(e.answer, citeColor = Flow.Indigo), style = MaterialTheme.typography.bodyMedium, color = c.text) }
                            Text(
                                "remove", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Rose,
                                modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                                    .clickable { viewModel.removeExploration(m, i) }.padding(vertical = Gap.s)
                            )
                        }
                    }
                }
            }
        }
        if (editing) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                    GlassButton("cancel", onClick = { editing = false }, modifier = Modifier.weight(1f))
                    GradientButton("save", onClick = {
                        viewModel.updateMemory(m.copy(
                            title = title.ifBlank { m.title }, aiSummary = summary,
                            rawContent = com.keepsakeai.app.explore.Explorations.join(body, explored?.second.orEmpty())
                        ))
                        editing = false
                    }, modifier = Modifier.weight(1f))
                }
            }
        } else {
            item {
                GradientButton(
                    "ask pilot about this",
                    brush = Flow.auroraSweep,
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = { viewModel.askAbout(m) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            // The intents engine's view of this card: what it means to do, and its state.
            item { com.keepsakeai.app.ui.screens.IntentChips(viewModel, m.id, m.title) }
            if (com.keepsakeai.app.travel.Trips.isTrip(m)) item {
                GradientButton("Open trip mode", onClick = { viewModel.closeAllMemories(); viewModel.overlay.value = "trip:${m.id}" }, modifier = Modifier.fillMaxWidth())
            }
            if (com.keepsakeai.app.places.BucketList.isPlace(m)) item {
                val spot = com.keepsakeai.app.places.BucketList.spot(m)
                val watching = com.keepsakeai.app.intents.PlaceAlerts.canWatch(context)
                var spotDialog by remember(m.id) { mutableStateOf(false) }
                var spotText by remember(m.id) { mutableStateOf("") }
                GlassCard(Modifier.fillMaxWidth(), onClick = { spotDialog = true }) {
                    Text(
                        when { !watching -> "Nearby reminder off"; spot == null -> "Nearby reminder off"; else -> "Nearby reminder on" },
                        fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = if (watching && spot != null) c.text else Flow.Rose
                    )
                    Text(
                        when {
                            !watching -> "trove needs location set to \"Allow all the time\". Turn on errand alerts in Settings."
                            spot == null -> "trove couldn't find where ${com.keepsakeai.app.places.BucketList.name(m)} is. Tap to type its area or address."
                            else -> "You'll get a nudge within ${com.keepsakeai.app.intents.PlaceAlerts.BUCKET_RADIUS_M.toInt()} m of it. Tap to move the pin."
                        },
                        fontSize = Ts.meta, color = c.muted
                    )
                }
                if (spotDialog) AlertDialog(
                    onDismissRequest = { spotDialog = false },
                    title = { Text("Where is ${com.keepsakeai.app.places.BucketList.name(m)}?") },
                    text = { GlassField(spotText, { spotText = it }, "Area or address, e.g. JP Nagar 2nd Phase") },
                    confirmButton = { TextButton(onClick = { viewModel.setSpot(m, spotText); spotDialog = false }, enabled = spotText.trim().length >= 3) { Text("Save") } },
                    dismissButton = { TextButton(onClick = { spotDialog = false }) { Text("Cancel") } }
                )
            }
            if (com.keepsakeai.app.places.BucketList.canTickOff(m)) item {
                val done = com.keepsakeai.app.places.BucketList.isDone(m)
                val isPlace = "to try" in m.tagsCsv.lowercase()
                GlassButton(
                    when { done -> "ticked off ✓ · undo"; isPlace -> "been there · tick it off"; else -> "seen it · tick it off" },
                    onClick = {
                        if (!done) {
                            confettiKey++
                            if (com.keepsakeai.app.ui.theme.ThemeStore.palette.arcade) com.keepsakeai.app.ui.components.playCoin()
                        }
                        viewModel.updateMemory(com.keepsakeai.app.places.BucketList.withDone(m, !done))
                        com.keepsakeai.app.intents.PlaceAlerts.sync(context, afterMs = 3000)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            // Who it's with, and an "after" photo once it's ticked off.
            if (com.keepsakeai.app.places.BucketList.canTickOff(m)) item {
                val who = com.keepsakeai.app.places.Together.people(m)
                var askWho by remember(m.id) { mutableStateOf(false) }
                var name by remember(m.id) { mutableStateOf("") }
                val pickAfter = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(5)
                ) { uris -> viewModel.addPhotos(m, uris) }
                Row(
                    Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalAlignment = Alignment.CenterVertically
                ) {
                    who.forEach { p ->
                        Pill("with $p ✕", true, { viewModel.updateMemory(com.keepsakeai.app.places.Together.withoutPerson(m, p)) })
                    }
                    Pill(if (who.isEmpty()) "do it with…" else "+ someone", false, { askWho = true })
                    if (com.keepsakeai.app.places.BucketList.isDone(m)) Pill("add a photo from it", false, {
                        pickAfter.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                }
                if (askWho) AlertDialog(
                    onDismissRequest = { askWho = false },
                    title = { Text("Who's it with?") },
                    text = {
                        Column {
                            Text("trove reminds you when your calendar shows you're seeing them.", fontSize = Ts.meta, color = c.muted)
                            Spacer(Modifier.height(Gap.s))
                            GlassField(name, { name = it }, "Name, e.g. Arun")
                        }
                    },
                    confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { viewModel.updateMemory(com.keepsakeai.app.places.Together.withPerson(m, name)); askWho = false; name = "" }) { Text("Save") } },
                    dismissButton = { TextButton(onClick = { askWho = false }) { Text("Cancel") } }
                )
            }
            // Next steps that fit what the card is: a meal out, a thing to buy, a film, a place…
            item {
                val allIntents by viewModel.intents.collectAsState()
                val kinds = allIntents.filter { it.memoryId == m.id }.map { it.kind }.toSet()
                val cc = com.keepsakeai.app.explore.CardContext
                val kind = cc.kind(
                    m.title, m.aiSummary, m.tagsCsv, m.rawContent, m.collectionName,
                    hasPhotos = m.photoUrisCsv.isNotBlank(),
                    hasPlace = m.lat != null || "Location:" in m.rawContent,
                    fromInbox = m.source == com.keepsakeai.app.data.local.CaptureSource.EMAIL || m.source == com.keepsakeai.app.data.local.CaptureSource.UPI_MESSAGE,
                    intentKinds = kinds,
                )
                val actions = cc.actions(kind)
                if (actions.isNotEmpty()) {
                    val checking by viewModel.checkingPrices.collectAsState()
                    val busy = m.id in checking
                    val done = com.keepsakeai.app.explore.Explorations.split(m.rawContent).second.map { it.question.substringBefore(":") }.toSet()
                    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                        if (kind == com.keepsakeai.app.explore.CardContext.Kind.DINING) {
                            val tp = com.keepsakeai.app.explore.TasteProfile
                            Pill(if (tp.loved(m)) "♥ loved it" else "♡ loved it", tp.loved(m), { viewModel.markTaste(m, tp.LOVED) })
                            Pill("not again", tp.notAgain(m), { viewModel.markTaste(m, tp.NOT_AGAIN) })
                        }
                        actions.forEach { a ->
                            val again = a.lookup != null && a.lookup in done
                            Pill(
                                when { busy -> "looking…"; again -> a.label + " ↻"; else -> a.label }, false,
                                { if (!busy) viewModel.runCardAction(m, a) }
                            )
                        }
                    }
                }
            }
        }

        // Related by meaning
        if (related.isNotEmpty()) {
            item { SectionLabel("related memories", modifier = Modifier.padding(top = Gap.s)) }
            items(related, key = { it.id }) { r ->
                val (ra, _) = collectionAccent(r.collectionName)
                GlassCard(Modifier.fillMaxWidth(), onClick = { viewModel.openMemory(r.id) }, padding = PaddingValues(Gap.m)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(ra))
                        Spacer(Modifier.width(Gap.m))
                        Column(Modifier.weight(1f)) {
                            Text(r.title, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.aiSummary, fontSize = Ts.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (r.threadKey == m.threadKey && m.threadKey != "General") {
                            Text("same thread", fontSize = Ts.caption, fontWeight = FontWeight.Bold, color = Flow.Indigo)
                        }
                    }
                }
            }
        }
    }
    com.keepsakeai.app.ui.components.ConfettiBurst(confettiKey)
    }
}

@Composable
private fun IconPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: androidx.compose.ui.graphics.Color = Flow.Indigo, onClick: () -> Unit) {
    val c = LocalFlow.current
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(c.glass).clickable(onClick = onClick).padding(horizontal = Gap.m, vertical = Gap.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Gap.xs))
        Text(label, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text)
    }
}
