package com.keepsakeai.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.keepsakeai.app.phone.PhoneAlbums
import com.keepsakeai.app.phone.PhoneCare
import com.keepsakeai.app.phone.PhoneFile
import com.keepsakeai.app.phone.PhoneFolders
import com.keepsakeai.app.phone.PhoneKinds
import com.keepsakeai.app.phone.PhoneScanner
import com.keepsakeai.app.phone.PhoneSearch
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.GlassField
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.components.SectionLabel
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PhoneTab(val label: String) { SEARCH("search"), ALBUMS("albums"), LOST("lost & found"), TIDY("tidy up") }

/** The "on phone" hub: search the phone's photos and files, albums trove made, lost & found, and tidy-up. All on the phone. */
fun LazyStaggeredGridScope.phoneItems(viewModel: MindSpaceViewModel) {
    item(span = StaggeredGridItemSpan.FullLine, key = "phoneBody") { PhoneBody(viewModel) }
}

@Composable
private fun PhoneBody(viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val state by viewModel.phone.collectAsState()
    val status by viewModel.phoneStatus.collectAsState()
    var hasMedia by remember { mutableStateOf(PhoneScanner.hasMedia(context)) }
    var partial by remember { mutableStateOf(PhoneScanner.hasPartialMedia(context)) }
    var folders by remember { mutableStateOf(PhoneFolders.all(context)) }
    var tab by rememberSaveable { mutableStateOf(PhoneTab.SEARCH.name) }
    val handoff by viewModel.phoneQuery.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(handoff) { if (handoff.isNotBlank()) { query = handoff; tab = PhoneTab.SEARCH.name; viewModel.phoneQuery.value = "" } }

    val askMedia = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasMedia = PhoneScanner.hasMedia(context); partial = PhoneScanner.hasPartialMedia(context)
        if (hasMedia || partial) viewModel.refreshPhone()
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { viewModel.addPhoneFolder(uri); folders = PhoneFolders.all(context) }
    }
    // Android won't hand over Download itself through the folder picker: pick files from it, or turn on All files access.
    var pickedCount by remember { mutableIntStateOf(PhoneFolders.files(context).size) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { viewModel.addPhoneFiles(uris); pickedCount = PhoneFolders.files(context).size }
    }
    var allFiles by remember { mutableStateOf(PhoneScanner.hasAllFiles()) }
    val allFilesSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allFiles = PhoneScanner.hasAllFiles()
        viewModel.refreshPhone()
    }
    LaunchedEffect(Unit) {
        viewModel.loadPhone()
        // Catch new photos when the hub opens (at most every few minutes; the background job does the rest).
        if ((hasMedia || partial || folders.isNotEmpty()) && System.currentTimeMillis() - PhoneFolders.lastScan(context) > 5 * 60_000) viewModel.refreshPhone()
    }

    Column(verticalArrangement = Arrangement.spacedBy(Gap.m)) {
        if (!hasMedia) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    if (partial) "trove can see only the photos you picked" else "Search your phone's photos, videos and files",
                    style = MaterialTheme.typography.titleSmall, color = c.text
                )
                Text(
                    "Find things by place, date or the words in them, get albums for trips and events, rescue what's in the bin and clear out copies. " +
                        "Everything is read on the phone; nothing is sent anywhere.",
                    fontSize = Ts.meta, color = c.muted, modifier = Modifier.padding(top = Gap.xs)
                )
                Spacer(Modifier.size(Gap.m))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GradientButton(if (partial) "allow all photos" else "allow photos & videos", onClick = { askMedia.launch(PhoneScanner.mediaPermissions()) })
                    Spacer(Modifier.width(Gap.s))
                    GlassButton("pick a folder", onClick = { pickFolder.launch(null) }, icon = Icons.Rounded.Folder)
                }
            }
        }

        var places by remember { mutableStateOf(PhoneScanner.hasPhotoPlaces(context)) }
        val askPlaces = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            places = ok
            if (ok) viewModel.relocatePhone()
        }
        if ((hasMedia || partial) && !places && android.os.Build.VERSION.SDK_INT >= 29) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Let trove read where photos were taken", style = MaterialTheme.typography.titleSmall, color = c.text)
                Text("Android hides photo locations unless you allow it. Places in search and trip albums need it.", fontSize = Ts.meta, color = c.muted)
                Spacer(Modifier.size(Gap.s))
                GlassButton("allow photo locations", onClick = { askPlaces.launch(android.Manifest.permission.ACCESS_MEDIA_LOCATION) })
            }
        }

        // What's indexed, and the folders you picked.
        val counts = remember(state.files) { state.files.groupingBy { it.kind }.eachCount() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    listOfNotNull(
                        counts["photo"]?.let { "%,d photos".format(it) }, counts["video"]?.let { "%,d videos".format(it) },
                        counts["audio"]?.let { "%,d songs".format(it) }, counts["doc"]?.let { "%,d files".format(it) },
                    ).joinToString(" · ").ifBlank { if (state.loaded) "nothing read yet" else "…" },
                    fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text
                )
                if (status.isNotBlank()) Text(status, fontSize = Ts.meta, color = c.muted)
            }
            Icon(
                Icons.Rounded.Refresh, "Read the phone again", tint = c.muted,
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable { viewModel.refreshPhone() }.padding(Gap.s)
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            items(folders, key = { it.toString() }) { f ->
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(c.glass).border(1.dp, c.glassBorder, RoundedCornerShape(50))
                        .padding(start = Gap.m, end = Gap.xs, top = Gap.xs, bottom = Gap.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = Flow.Indigo, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(Gap.xs))
                    Text(PhoneFolders.label(f), fontSize = Ts.meta, color = c.text)
                    Icon(
                        Icons.Rounded.Close, "Stop reading this folder", tint = c.muted,
                        modifier = Modifier.size(24.dp).clip(CircleShape).clickable { viewModel.removePhoneFolder(f); folders = PhoneFolders.all(context) }.padding(Gap.xs)
                    )
                }
            }
            if (allFiles) item {
                Pill("Download & Documents", false, { PhoneScanner.allFilesSettings(context)?.let { allFilesSettings.launch(it) } }, icon = Icons.Rounded.Folder)
            }
            if (pickedCount > 0) item { Pill("$pickedCount picked file${if (pickedCount == 1) "" else "s"}", false, {}, icon = Icons.Rounded.Description) }
            item {
                Pill("folder", false, { pickFolder.launch(null) }, icon = Icons.Rounded.Add)
            }
            item {
                Pill("files", false, { pickFiles.launch(arrayOf("*/*")) }, icon = Icons.Rounded.Add)
            }
        }
        if (!allFiles && android.os.Build.VERSION.SDK_INT >= 30) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.glass).padding(horizontal = Gap.m, vertical = Gap.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Read Download and Documents", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text(
                        "Android keeps these from the folder picker. Turning on \"All files access\" lets trove read just these two; switch it off any time.",
                        fontSize = Ts.meta, color = c.muted
                    )
                }
                Text(
                    "turn on", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { PhoneScanner.allFilesSettings(context)?.let { allFilesSettings.launch(it) } }.padding(Gap.s)
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            items(PhoneTab.entries.toList()) { t ->
                val n = when (t) {
                    PhoneTab.ALBUMS -> state.albums.size
                    PhoneTab.LOST -> state.bin.size + state.atRisk.size
                    PhoneTab.TIDY -> state.tidy.sumOf { it.clear.size }
                    else -> 0
                }
                Pill(if (n > 0) "${t.label} ($n)" else t.label, tab == t.name, { tab = t.name })
            }
        }

        when (PhoneTab.valueOf(tab)) {
            PhoneTab.SEARCH -> SearchTab(state.files, query, { query = it }, viewModel)
            PhoneTab.ALBUMS -> AlbumsTab(state.albums, viewModel)
            PhoneTab.LOST -> LostTab(state, viewModel)
            PhoneTab.TIDY -> { StorageCard(state.storage); TidyTab(state.tidy, viewModel) }
        }
    }
}

// ── Search ─────────────────────────────────────────────────────────

@Composable
private fun SearchTab(files: List<PhoneFile>, query: String, onQuery: (String) -> Unit, viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    GlassField(value = query, onValueChange = onQuery, placeholder = "Screenshots from Kodaikanal, car insurance pdf…", leadingIcon = Icons.Rounded.Search)
    val hits = remember(query, files) { PhoneSearch.search(query, files, System.currentTimeMillis()) }
    var shown by remember(query) { mutableIntStateOf(40) }
    when {
        query.isBlank() -> {
            Text("Try a place, a month, a kind of file, or words inside one: \"videos last diwali\", \"bills march\", \"wifi password screenshot\".", fontSize = Ts.meta, color = c.muted)
            val recent = remember(files) { files.filter { it.kind == "photo" || it.kind == "video" }.take(12) }
            if (recent.isNotEmpty()) { SectionLabel("latest"); ThumbGrid(recent) }
        }
        hits.isEmpty() -> Text("Nothing on the phone matches that yet.", fontSize = Ts.meta, color = c.muted)
        else -> {
            SectionLabel("on your phone", trailing = "${hits.size} found")
            val pics = hits.filter { it.file.kind == "photo" || it.file.kind == "video" }
            val rest = hits - pics.toSet()
            if (pics.isNotEmpty()) ThumbGrid(pics.take(shown).map { it.file })
            rest.take(shown).forEach { h -> FileRow(h.file, h.why) }
            if (hits.size > shown) GlassButton("show more", onClick = { shown += 60 })
            if (pics.isNotEmpty()) GlassButton("keep the first ${minOf(pics.size, 10)} in trove", onClick = { viewModel.keepPhoneFiles(pics.take(10).map { it.file }) })
        }
    }
}

// ── Albums ─────────────────────────────────────────────────────────

@Composable
private fun AlbumsTab(albums: List<PhoneAlbums.Album>, viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val album = albums.firstOrNull { it.key == open }
    if (album != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ArrowBack, "Back to albums", tint = c.text, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { open = null }.padding(Gap.s))
            Column(Modifier.weight(1f)) {
                Text(album.title, style = MaterialTheme.typography.titleSmall, color = c.text)
                Text(album.subtitle, fontSize = Ts.meta, color = c.muted)
            }
        }
        val best = remember(album.key, album.files) { PhoneAlbums.highlights(album.files) }
        if (album.files.count { it.kind == "photo" } > best.size && best.isNotEmpty()) {
            SectionLabel("highlights")
            ThumbGrid(best)
            SectionLabel("everything", trailing = "${album.files.size}")
        }
        var shown by remember(album.key) { mutableIntStateOf(60) }
        ThumbGrid(album.files.take(shown))
        if (album.files.size > shown) GlassButton("show more", onClick = { shown += 90 })
        GlassButton("keep in trove", onClick = { viewModel.keepPhoneFiles(album.files.filter { it.kind == "photo" }.take(10)) })
        return
    }
    if (albums.isEmpty()) {
        Text("Albums appear once trove has read where and when your photos were taken. Trips, busy evenings and sorted screenshots show up here.", fontSize = Ts.meta, color = c.muted)
        return
    }
    listOf(PhoneAlbums.Type.TRIP to "trips", PhoneAlbums.Type.EVENT to "events", PhoneAlbums.Type.SCREENS to "screenshots").forEach { (type, label) ->
        val list = albums.filter { it.type == type }
        if (list.isEmpty()) return@forEach
        SectionLabel(label, trailing = "${list.size}")
        list.take(if (type == PhoneAlbums.Type.EVENT) 12 else 20).forEach { a ->
            GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(Gap.m), onClick = { open = a.key }) {
                Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs)) {
                    a.files.filter { it.kind == "photo" }.take(4).forEach { f -> Thumb(f, Modifier.weight(1f)) }
                    repeat((4 - a.files.count { it.kind == "photo" }.coerceAtMost(4)).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
                Text(a.title, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.padding(top = Gap.s))
                Text(a.subtitle, fontSize = Ts.meta, color = c.muted)
            }
        }
    }
}

// ── Lost & found ───────────────────────────────────────────────────

@Composable
private fun LostTab(state: MindSpaceViewModel.PhoneState, viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val binLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) viewModel.refreshPhone()
    }
    fun restore(uris: List<Uri>) {
        PhoneScanner.binRequest(context, uris, toBin = false)?.let { binLauncher.launch(IntentSenderRequest.Builder(it).build()) }
    }

    SectionLabel("in the phone's bin", trailing = if (state.bin.isEmpty()) null else "${state.bin.size}")
    if (state.bin.isEmpty()) {
        Text(
            "Nothing in the phone's 30-day bin. Your gallery app may keep its own \"recently deleted\" album, which only it can open.",
            fontSize = Ts.meta, color = c.muted
        )
    } else {
        state.bin.take(30).forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = Gap.xs)) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(c.glass), contentAlignment = Alignment.Center) {
                    Icon(if (b.kind == "video") Icons.Rounded.PlayCircle else Icons.Rounded.Description, null, tint = c.muted)
                    AsyncImage(model = b.uri, contentDescription = b.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(Gap.m))
                Column(Modifier.weight(1f)) {
                    Text(b.name, fontSize = Ts.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val days = ((b.expiresAt - System.currentTimeMillis()) / 86_400_000).coerceAtLeast(0)
                    Text("${fileSize(b.size)} · gone for good in $days day${if (days == 1L) "" else "s"}", fontSize = Ts.meta, color = c.muted)
                }
                Text("restore", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Emerald,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { restore(listOf(b.uri)) }.padding(Gap.s))
            }
        }
        if (state.bin.size > 1) GlassButton("restore all ${state.bin.size}", onClick = { restore(state.bin.map { it.uri }) })
    }

    Spacer(Modifier.size(Gap.s))
    if (state.expiring.isNotEmpty()) {
        SectionLabel("documents that expire", trailing = "${state.expiring.size}")
        Text("End dates found inside your files. Add one to expiries and trove reminds you before it lapses.", fontSize = Ts.meta, color = c.muted)
        state.expiring.take(15).forEach { e ->
            FileRow(e.file, "${e.what} · ends ${fmtDate(e.endsAt)}", action = "remind me") { viewModel.remindPhoneExpiry(e) }
        }
        Spacer(Modifier.size(Gap.s))
    }
    SectionLabel("only in WhatsApp", trailing = if (state.atRisk.isEmpty()) null else "${state.atRisk.size}")
    if (state.atRisk.isEmpty()) {
        Text("Tickets, bills, IDs and warranties that only came through a chat app show up here once trove has read them.", fontSize = Ts.meta, color = c.muted)
    } else {
        Text("Chat apps clear old media to save space. Keep the ones that matter in trove.", fontSize = Ts.meta, color = c.muted)
        state.atRisk.take(40).forEach { r ->
            FileRow(r.file, r.what, action = if (r.file.kind == "photo") "keep" else null) { viewModel.keepPhoneFiles(listOf(r.file)) }
        }
    }
}

// ── Tidy up ────────────────────────────────────────────────────────

@Composable
private fun TidyTab(groups: List<PhoneCare.TidyGroup>, viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val binLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) viewModel.refreshPhone()
    }
    if (groups.isEmpty()) {
        Text("Nothing to clear right now. trove checks for copies, similar shots, blurry photos, greeting forwards and big old files as it reads the phone.", fontSize = Ts.meta, color = c.muted)
        return
    }
    val total = groups.sumOf { it.bytes }
    Text("About ${fileSize(total)} you could free. Nothing is removed until you confirm, and photos and videos go to the phone's bin for 30 days.", fontSize = Ts.meta, color = c.muted)
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    PhoneCare.TidyKind.entries.forEach { kind ->
        val sets = groups.filter { it.kind == kind }
        if (sets.isEmpty()) return@forEach
        val clear = sets.flatMap { it.clear }
        GlassCard(Modifier.fillMaxWidth(), onClick = { open = if (open == kind.name) null else kind.name }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(kind.title, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text("${clear.size} · ${fileSize(clear.sumOf { it.size })} · ${kind.note.lowercase()}", fontSize = Ts.meta, color = c.muted)
                }
            }
            if (open == kind.name) {
                // Everything suggested starts ticked; tap a picture to keep it.
                var picked by remember(kind, clear) { mutableStateOf(clear.filter { PhoneCare.canBin(it) || PhoneCare.canDelete(it) }.map { it.uri }.toSet()) }
                Spacer(Modifier.size(Gap.s))
                if (kind == PhoneCare.TidyKind.BURSTS || kind == PhoneCare.TidyKind.COPIES) {
                    sets.take(15).forEach { s ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs), modifier = Modifier.padding(vertical = Gap.xs)) {
                            s.keep.forEach { f -> Thumb(f, Modifier.size(72.dp), badge = "keep") }
                            s.clear.take(4).forEach { f -> Thumb(f, Modifier.size(72.dp), ticked = f.uri in picked) { picked = picked.toggle(f.uri) } }
                        }
                    }
                } else if (clear.any { it.kind == "photo" || it.kind == "video" }) {
                    ThumbGrid(clear.take(60), ticked = picked) { f -> picked = picked.toggle(f.uri) }
                } else {
                    sets.flatMap { it.keep }.take(5).forEach { f -> FileRow(f, fileSize(f.size), action = "keeping") {} }
                    clear.take(30).forEach { f ->
                        val on = f.uri in picked
                        FileRow(f, fileSize(f.size), action = if (PhoneCare.canDelete(f)) (if (on) "✓ clear" else "keep") else null) { picked = picked.toggle(f.uri) }
                    }
                }
                val deletable = clear.filter { it.uri in picked && PhoneCare.canDelete(it) }
                var confirm by remember { mutableStateOf(false) }
                if (deletable.isNotEmpty()) GradientButton("delete ${deletable.size} · ${fileSize(deletable.sumOf { it.size })}", onClick = { confirm = true })
                if (confirm) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Delete ${deletable.size} file${if (deletable.size == 1) "" else "s"}?") },
                    text = { Text("These go for good; they don't go to a bin. Photos and videos aren't touched here.") },
                    confirmButton = { androidx.compose.material3.TextButton(onClick = { confirm = false; viewModel.deletePhoneFiles(deletable) }) { Text("delete") } },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = false }) { Text("cancel") } },
                )
                if (kind == PhoneCare.TidyKind.OLD_APKS && clear.none { PhoneCare.canDelete(it) })
                    Text("Turn on \"Read Download and Documents\" above so trove can delete these for you.", fontSize = Ts.meta, color = c.muted)
                val binnable = clear.filter { it.uri in picked && PhoneCare.canBin(it) }
                Spacer(Modifier.size(Gap.s))
                if (binnable.isNotEmpty()) GradientButton("move ${binnable.size} to the bin", onClick = {
                    PhoneScanner.binRequest(context, binnable.map { Uri.parse(it.uri) }, toBin = true)
                        ?.let { binLauncher.launch(IntentSenderRequest.Builder(it).build()) }
                })
                else if (clear.none { PhoneCare.canBin(it) || PhoneCare.canDelete(it) }) Text("Open these in your files app to remove them.", fontSize = Ts.meta, color = c.muted)
            }
        }
    }
}

private fun Set<String>.toggle(s: String) = if (s in this) this - s else this + s

// ── Pieces ─────────────────────────────────────────────────────────

@Composable
private fun ThumbGrid(files: List<PhoneFile>, ticked: Set<String>? = null, onTick: ((PhoneFile) -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(Gap.xs)) {
        files.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs)) {
                row.forEach { f ->
                    Thumb(f, Modifier.weight(1f), ticked = ticked?.let { f.uri in it }, onClick = onTick?.let { t -> { t(f) } })
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Thumb(f: PhoneFile, modifier: Modifier, badge: String? = null, ticked: Boolean? = null, onClick: (() -> Unit)? = null) {
    val c = LocalFlow.current
    val context = LocalContext.current
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(c.glass)
            .clickable { if (onClick != null) onClick() else open(context, f) },
        contentAlignment = Alignment.Center
    ) {
        if (f.kind == "photo" || f.kind == "video") {
            val model = remember(f.uri) {
                coil.request.ImageRequest.Builder(context).data(Uri.parse(f.uri)).apply {
                    if (f.kind == "video") decoderFactory(coil.decode.VideoFrameDecoder.Factory())
                }.crossfade(true).build()
            }
            AsyncImage(model = model, contentDescription = f.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else Icon(if (f.kind == "audio") Icons.Rounded.AudioFile else Icons.Rounded.Description, null, tint = c.muted)
        if (f.kind == "video") Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.size(22.dp))
        if (badge != null) Text(
            badge, fontSize = Ts.caption, fontWeight = FontWeight.Bold, color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(50)).background(Flow.Emerald).padding(horizontal = 6.dp, vertical = 1.dp)
        )
        if (ticked != null) Icon(
            Icons.Rounded.CheckCircle, if (ticked) "Will be cleared" else "Kept",
            tint = if (ticked) Flow.Rose else Color.White.copy(alpha = 0.6f),
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = if (ticked) 0.15f else 0.3f))
        )
    }
}

@Composable
private fun FileRow(f: PhoneFile, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    val c = LocalFlow.current
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open(context, f) }.padding(vertical = Gap.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumb(f, Modifier.size(52.dp))
        Spacer(Modifier.width(Gap.m))
        Column(Modifier.weight(1f)) {
            Text(f.name, fontSize = Ts.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(fmtDate(f.takenAt), f.folder.substringAfterLast('/'), detail).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = Ts.meta, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        if (action != null) Text(
            action, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Emerald,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onAction).padding(Gap.s)
        )
    }
}

private fun fmtDate(ms: Long) = if (ms <= 0) "" else SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(ms))

fun fileSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

private fun open(context: Context, f: PhoneFile) {
    var uri = Uri.parse(f.uri)
    // Files read directly (All files access) go out through trove's file provider; apps can't open file:// links.
    if (uri.scheme == "file") uri = runCatching {
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", java.io.File(uri.path!!))
    }.getOrElse { return }
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, f.mime.ifBlank { "*/*" })
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(i) }
}

/** The few best phone matches, for the home search. */
@Composable
fun PhoneSearchPeek(viewModel: MindSpaceViewModel, query: String, onSeeAll: () -> Unit) {
    val c = LocalFlow.current
    val state by viewModel.phone.collectAsState()
    LaunchedEffect(Unit) { if (!state.loaded) viewModel.loadPhone() }
    val hits = remember(query, state.files) { PhoneSearch.search(query, state.files, System.currentTimeMillis(), limit = 60) }
    if (hits.isEmpty()) return
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("on your phone", style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
            Text(
                "see all ${hits.size} →", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onSeeAll).padding(Gap.xs)
            )
        }
        Spacer(Modifier.size(Gap.s))
        val pics = hits.filter { it.file.kind == "photo" || it.file.kind == "video" }.take(4).map { it.file }
        if (pics.isNotEmpty()) ThumbGrid(pics)
        hits.filter { it.file.kind == "doc" || it.file.kind == "audio" }.take(3).forEach { h -> FileRow(h.file, h.why) }
    }
}

/** A way in from the home feed: "explore your phone", with a peek at the latest photos and what's waiting. */
@Composable
fun PhoneHomeCard(viewModel: MindSpaceViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val state by viewModel.phone.collectAsState()
    val allowed = remember { PhoneScanner.hasMedia(context) || PhoneScanner.hasPartialMedia(context) || PhoneFolders.all(context).isNotEmpty() }
    LaunchedEffect(Unit) { if (allowed && !state.loaded) viewModel.loadPhone() }
    GlassCard(modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Flow.Indigo.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PhotoLibrary, null, tint = Flow.Indigo, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(Gap.m))
            Column(Modifier.weight(1f)) {
                Text("explore your phone", style = MaterialTheme.typography.titleSmall, color = c.text)
                val photos = state.files.count { it.kind == "photo" || it.kind == "video" }
                val free = state.tidy.sumOf { it.bytes }
                Text(
                    if (!allowed || !state.loaded || state.files.isEmpty()) "search photos and files, albums, lost & found, tidy up"
                    else listOfNotNull(
                        "%,d photos & videos".format(photos),
                        state.albums.size.takeIf { it > 0 }?.let { "$it albums" },
                        free.takeIf { it > 50L * 1024 * 1024 }?.let { "${fileSize(it)} to free" },
                    ).joinToString(" · "),
                    fontSize = Ts.meta, color = c.muted
                )
            }
            Text("open →", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo)
        }
        val recent = remember(state.files) { state.files.filter { it.kind == "photo" && PhoneKinds.fromCamera(it) }.take(4) }
        if (recent.size == 4) {
            Spacer(Modifier.size(Gap.m))
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs)) {
                recent.forEach { f -> Thumb(f, Modifier.weight(1f), onClick = onOpen) }
            }
        }
    }
}

/** Where the space goes, among what trove can see, plus the phone's own free space. */
@Composable
private fun StorageCard(slices: List<PhoneCare.Slice>) {
    val c = LocalFlow.current
    if (slices.isEmpty()) return
    val stat = remember { runCatching { android.os.StatFs(android.os.Environment.getDataDirectory().path) }.getOrNull() }
    val total = slices.sumOf { it.bytes }.coerceAtLeast(1)
    val colors = listOf(Flow.Indigo, Flow.Sky, Flow.Emerald, Flow.Amber, Flow.Rose, Flow.Purple, c.muted, c.muted)
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("storage", style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
            stat?.let { Text("${fileSize(it.availableBytes)} free of ${fileSize(it.totalBytes)}", fontSize = Ts.meta, color = c.muted) }
        }
        Spacer(Modifier.size(Gap.s))
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50))) {
            slices.forEachIndexed { i, sl ->
                val w = (sl.bytes.toFloat() / total).coerceAtLeast(0.01f)
                Box(Modifier.weight(w).fillMaxSize().background(colors[i.coerceAtMost(colors.lastIndex)]))
            }
        }
        Spacer(Modifier.size(Gap.s))
        slices.take(7).forEachIndexed { i, sl ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(colors[i.coerceAtMost(colors.lastIndex)]))
                Spacer(Modifier.width(Gap.s))
                Text(sl.label, fontSize = Ts.meta, color = c.text, modifier = Modifier.weight(1f))
                Text("${fileSize(sl.bytes)} · ${"%,d".format(sl.count)}", fontSize = Ts.meta, color = c.muted)
            }
        }
    }
}

/** Home: photos from this day in earlier years, from the camera roll. */
@Composable
fun PhoneOnThisDayCard(viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val state by viewModel.phone.collectAsState()
    LaunchedEffect(Unit) {
        if (!state.loaded && (PhoneScanner.hasMedia(context) || PhoneScanner.hasPartialMedia(context))) viewModel.loadPhone()
    }
    val (year, photos) = state.onThisDay.firstOrNull() ?: return
    val ago = java.time.LocalDate.now().year - year
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (ago == 1) "a year ago today" else "$ago years ago today", style = MaterialTheme.typography.titleSmall, color = c.text,
                modifier = Modifier.weight(1f)
            )
            Text("${photos.size} photo${if (photos.size == 1) "" else "s"} · $year", fontSize = Ts.meta, color = c.muted)
        }
        Spacer(Modifier.size(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs)) {
            PhoneAlbums.highlights(photos, 4).forEach { f -> Thumb(f, Modifier.weight(1f)) }
            repeat((4 - photos.size.coerceAtMost(4)).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
        }
        val earlier = state.onThisDay.drop(1).map { it.first }
        if (earlier.isNotEmpty()) Text("also on this day in " + earlier.joinToString(", "), fontSize = Ts.caption, color = c.muted, modifier = Modifier.padding(top = Gap.xs))
    }
}

/** Trip screen: the trip's photos from the phone, best ones first. */
@Composable
fun TripPhotosCard(viewModel: MindSpaceViewModel, start: java.time.LocalDate, end: java.time.LocalDate) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val state by viewModel.phone.collectAsState()
    LaunchedEffect(Unit) {
        if (!state.loaded && (PhoneScanner.hasMedia(context) || PhoneScanner.hasPartialMedia(context))) viewModel.loadPhone()
    }
    val zone = java.time.ZoneId.systemDefault()
    val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val photos = remember(state.files, from, to) { state.files.filter { PhoneKinds.fromCamera(it) && it.takenAt in from until to } }
    if (photos.isEmpty()) return
    val best = remember(photos) { PhoneAlbums.highlights(photos, 8) }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("photos from the trip", style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
            Text("${photos.size} on your phone", fontSize = Ts.meta, color = c.muted)
        }
        Spacer(Modifier.size(Gap.s))
        ThumbGrid(best)
        Spacer(Modifier.size(Gap.s))
        GlassButton("keep the highlights in trove", onClick = { viewModel.keepPhoneFiles(best) })
    }
}
