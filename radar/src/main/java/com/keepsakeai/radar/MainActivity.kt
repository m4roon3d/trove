package com.keepsakeai.radar

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.keepsakeai.core.Chip
import com.keepsakeai.core.Gemini
import com.keepsakeai.core.Keys
import com.keepsakeai.core.Look
import com.keepsakeai.core.LookTheme
import com.keepsakeai.core.Muted
import com.keepsakeai.core.Panel
import com.keepsakeai.core.Photos
import com.keepsakeai.core.SectionTitle
import com.keepsakeai.core.TroveExpiry
import com.keepsakeai.core.TroveLink
import com.keepsakeai.core.TroveLinkContract
import com.keepsakeai.core.TroveStrip
import com.keepsakeai.core.CompanionHeader
import com.keepsakeai.core.LabeledField
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.core.RadarMark
import com.keepsakeai.core.LookPicker
import androidx.compose.material.icons.outlined.Settings
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.theme.LocalFlow
import androidx.compose.material.icons.outlined.Close
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LookTheme(defaultPalette = "harbour") { RadarApp() } }
    }
}

private val dateFmt = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH)
private fun fmtDate(ms: Long) = if (ms > 0) dateFmt.format(Date(ms)) else "Not set"

private sealed interface Screen {
    data object Home : Screen
    data class Detail(val id: Long) : Screen
    data class Edit(val item: Item, val back: Screen) : Screen
    data object Settings : Screen
}

@Composable
private fun RadarApp() {
    val context = LocalContext.current
    val store = remember { RadarStore(context) }
    val link = remember { TroveLink(context, BuildConfig.TROVE_AUTHORITY) }
    val keys = remember { Keys(context, link) }
    val scope = rememberCoroutineScope()

    var items by remember { mutableStateOf(store.items()) }
    var troveExpiries by remember { mutableStateOf(emptyList<TroveExpiry>()) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    fun reload() {
        items = store.items()
        scope.launch { troveExpiries = withContext(Dispatchers.IO) { link.expiries() } }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // Every open: make sure trove has a card for each dated item (trove may have been installed since, or
        // tidied a card away), then show what trove knows.
        withContext(Dispatchers.IO) {
            store.items().filter { it.endsMillis > 0 }.forEach { i ->
                link.post("radar", "item-${i.id}", Radar.troveTitle(i), i.endsMillis, "expiry", troveId = i.troveId)
                    ?.let { id -> if (id != i.troveId) store.save(i.copy(troveId = id)) }
            }
        }
        reload()
    }

    /** Saves the item and keeps trove's card in step: trove sends the heads-ups and writes the renewal guide. */
    fun saveAndSync(item: Item) {
        store.save(item)
        scope.launch(Dispatchers.IO) {
            val synced = when {
                item.endsMillis > 0 -> link.post("radar", "item-${item.id}", Radar.troveTitle(item), item.endsMillis, "expiry", troveId = item.troveId)
                    ?.let { item.copy(troveId = it) } ?: item
                item.troveId != null && TroveLinkContract.isCompanionId(item.troveId) -> { link.remove(item.troveId); item.copy(troveId = null) }
                else -> item
            }
            if (synced != item) store.save(synced)
            withContext(Dispatchers.Main) { reload() }
        }
    }

    fun delete(item: Item) {
        store.delete(item.id)
        item.photo?.let { File(it).delete() }
        // Only take away cards Radar made; an expiry trove found itself stays in trove.
        item.troveId?.takeIf { TroveLinkContract.isCompanionId(it) }?.let { id -> scope.launch(Dispatchers.IO) { link.remove(id) } }
        reload()
    }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (val s = screen) { is Screen.Edit -> s.back; else -> Screen.Home }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(
                items, troveExpiries, link,
                open = { screen = Screen.Detail(it.id) },
                add = { screen = Screen.Edit(Item(System.currentTimeMillis(), "", Group.HOME), Screen.Home) },
                adopt = { t ->
                    val name = Radar.nameFromTroveTitle(t.title)
                    screen = Screen.Edit(
                        Item(System.currentTimeMillis(), name, Radar.guessGroup(t.title),
                            kind = if (t.title.contains("warranty", true) || t.title.contains("guarantee", true)) "warranty" else "renewal",
                            endsMillis = t.atMillis, troveId = t.id),
                        Screen.Home,
                    )
                },
                settings = { screen = Screen.Settings },
            )
            Screen.Settings -> SettingsScreen(keys, link, back = { screen = Screen.Home })
            is Screen.Detail -> {
                val item = items.firstOrNull { it.id == s.id }
                if (item == null) androidx.compose.runtime.LaunchedEffect(s) { screen = Screen.Home }
                else DetailScreen(item, store, back = { screen = Screen.Home }, edit = { screen = Screen.Edit(item, s) }, delete = { delete(item); screen = Screen.Home })
            }
            is Screen.Edit -> EditScreen(s.item, keys, cancel = { screen = s.back }, save = { saveAndSync(it); screen = Screen.Detail(it.id) })
        }
    }
}

// ── Dashboard ────────────────────────────────────────────────────────────────────────────

@Composable
private fun statusChip(i: Item, now: Long) {
    val d = Radar.daysLeft(i, now)
    when (Radar.status(i, now)) {
        Status.ENDED -> Chip("Ended", Look.bad)
        Status.SOON -> Chip(when (d) { 0 -> "Today"; 1 -> "1 day"; else -> "$d days" }, Look.warn)
        Status.LATER -> Chip(if (d!! > 60) "${d / 30} months" else "$d days", Look.good)
        Status.NO_DATE -> Chip("No date", LocalFlow.current.muted)
    }
}

@Composable
private fun HomeScreen(items: List<Item>, trove: List<TroveExpiry>, link: TroveLink, open: (Item) -> Unit, add: () -> Unit, adopt: (TroveExpiry) -> Unit, settings: () -> Unit) {
    val now = System.currentTimeMillis()
    val soon = items.count { Radar.status(it, now) == Status.SOON }
    val ended = items.count { Radar.status(it, now) == Status.ENDED }
    val fromTrove = Radar.notYetIn(items, trove.map { it.id to it })
    var showAllTrove by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            item {
                CompanionHeader("warranties & renewals", "Radar", { RadarMark() }) {
                    IconButton(settings) { Icon(Icons.Outlined.Settings, "Settings", tint = LocalFlow.current.muted) }
                }
                TroveStrip(link, "Linked with trove: it sends the heads-ups and renewal guides.", "Install trove for heads-ups before things end.")
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Count("Ending in 30 days", soon, if (soon > 0) Look.warn else LocalFlow.current.text, Modifier.weight(1f).fillMaxHeight())
                    Count("Recently ended", ended, if (ended > 0) Look.bad else LocalFlow.current.text, Modifier.weight(1f).fillMaxHeight())
                    Count("Tracked", items.size, LocalFlow.current.text, Modifier.weight(1f).fillMaxHeight())
                }
            }
            if (fromTrove.isNotEmpty()) {
                item { SectionTitle("Found in trove") }
                item {
                    Panel {
                        Muted("trove spotted these end dates. Add one to keep its bill, serial and claims here.")
                        (if (showAllTrove) fromTrove else fromTrove.take(4)).forEach { t ->
                            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, style = MaterialTheme.typography.bodyLarge)
                                    Muted(fmtDate(t.atMillis))
                                }
                                TextButton({ adopt(t) }) { Text("Add") }
                            }
                        }
                        if (fromTrove.size > 4 && !showAllTrove) TextButton({ showAllTrove = true }) { Text("Show all ${fromTrove.size}") }
                    }
                }
            }
            if (items.isEmpty()) {
                item {
                    Panel(Modifier.padding(top = 16.dp)) {
                        Text("Nothing tracked yet", style = MaterialTheme.typography.titleLarge)
                        Muted("Tap Add and snap a bill, warranty card or policy. Gemini fills in the dates.")
                    }
                }
            }
            Group.entries.forEach { g ->
                val inGroup = items.filter { it.group == g }.sortedWith(compareBy({ it.endsMillis <= 0 }, { it.endsMillis }))
                if (inGroup.isNotEmpty()) {
                    item(key = "g-$g") { SectionTitle(g.label) }
                    items(inGroup, key = { it.id }) { i ->
                        Panel(Modifier.padding(bottom = 8.dp), onClick = { open(i) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(i.name, style = MaterialTheme.typography.titleMedium)
                                    Muted(
                                        when {
                                            Radar.status(i, now) == Status.ENDED -> (if (i.kind == "warranty") "Warranty ended " else "Lapsed ") + fmtDate(i.endsMillis)
                                            i.kind == "warranty" -> "Warranty ends " + fmtDate(i.endsMillis)
                                            else -> "Renew by " + fmtDate(i.endsMillis)
                                        }
                                    )
                                }
                                statusChip(i, now)
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(96.dp)) }
        }
        GradientButton("Add", add, Modifier.align(Alignment.BottomEnd).padding(20.dp), icon = Icons.Outlined.Add)
    }
}

@Composable
private fun Count(label: String, n: Int, color: Color, modifier: Modifier) {
    Panel(modifier) {
        Text(n.toString(), style = MaterialTheme.typography.headlineMedium, color = color)
        Muted(label)
    }
}

// ── Detail and claims ────────────────────────────────────────────────────────────────────

@Composable
private fun DetailScreen(thing: Item, store: RadarStore, back: () -> Unit, edit: () -> Unit, delete: () -> Unit) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    var claims by remember(thing.id) { mutableStateOf(store.claimsFor(thing.id)) }
    var addingClaim by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                IconButton(edit) { Icon(Icons.Outlined.Edit, "Edit") }
                IconButton({ confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete") }
            }
            Text(thing.name, style = MaterialTheme.typography.headlineMedium)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                statusChip(thing, now)
                Muted(thing.group.label + (if (thing.troveId != null) " · in trove" else ""))
            }
        }
        item {
            Panel(Modifier.padding(top = 16.dp)) {
                Fact(if (thing.kind == "warranty") "Warranty ends" else "Expires", fmtDate(thing.endsMillis))
                if (thing.purchaseMillis > 0) Fact("Bought", fmtDate(thing.purchaseMillis))
                listOf("Brand" to thing.brand, "Model" to thing.model, "Serial / policy no." to thing.serial,
                    "Seller" to thing.seller, "Price" to thing.price).forEach { (k, v) -> if (v.isNotBlank()) Fact(k, v) }
                if (thing.serviceContact.isNotBlank()) {
                    Fact("Service", thing.serviceContact)
                    contactIntent(thing.serviceContact)?.let { intent ->
                        TextButton({ runCatching { context.startActivity(intent) } }) { Text(if (intent.action == Intent.ACTION_DIAL) "Call service" else "Open") }
                    }
                }
                if (thing.notes.isNotBlank()) { Spacer(Modifier.height(8.dp)); Muted(thing.notes) }
            }
        }
        thing.photo?.let { path ->
            item {
                SectionTitle("Bill or card")
                AsyncImage(
                    model = File(path), contentDescription = "Bill photo", contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(16.dp))
                        .clickable {
                            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.photos", File(path))
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            }
                        },
                )
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Claims and service", Modifier.weight(1f))
                TextButton({ addingClaim = true }) { Text("Log one") }
            }
            if (claims.isEmpty()) Muted("Repairs, service visits, complaint numbers and AMCs go here, so you have them when you call.")
        }
        items(claims, key = { it.id }) { c ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.type, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Muted(fmtDate(c.atMillis))
                    IconButton({ store.deleteClaim(c.id); claims = store.claimsFor(thing.id) }, Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Delete, "Delete", Modifier.size(18.dp), tint = LocalFlow.current.muted)
                    }
                }
                listOfNotNull(c.ref.takeIf { it.isNotBlank() }?.let { "Ref $it" }, c.cost.takeIf { it.isNotBlank() }, c.notes.takeIf { it.isNotBlank() })
                    .forEach { Muted(it) }
                HorizontalDivider(Modifier.padding(top = 8.dp), color = LocalFlow.current.divider)
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
    if (addingClaim) ClaimDialog(thing.id, close = { addingClaim = false }) { store.saveClaim(it); claims = store.claimsFor(thing.id); addingClaim = false }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text("Delete ${thing.name} and its claims from Radar?" + if (thing.troveId != null && TroveLinkContract.isCompanionId(thing.troveId)) " Its trove card goes too." else "") },
            confirmButton = { TextButton({ confirmDelete = false; delete() }) { Text("Delete") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Keep") } },
        )
    }
}

private fun contactIntent(s: String): Intent? {
    Regex("(\\+?\\d[\\d\\s-]{7,}\\d)").find(s)?.let { return Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + it.value.filter { c -> c.isDigit() || c == '+' })) }
    Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+").find(s)?.let { return Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${it.value}")) }
    Regex("(https?://)?[\\w-]+(\\.[\\w-]+)+(/\\S*)?").find(s)?.let { m ->
        val url = if (m.value.startsWith("http")) m.value else "https://${m.value}"
        return Intent(Intent.ACTION_VIEW, Uri.parse(url))
    }
    return null
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Muted(label, Modifier.width(130.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClaimDialog(itemId: Long, close: () -> Unit, save: (Claim) -> Unit) {
    var type by remember { mutableStateOf(Radar.claimTypes.first()) }
    var at by remember { mutableStateOf(System.currentTimeMillis()) }
    var ref by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Log a claim or visit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Radar.claimTypes.forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t) }) }
                }
                TextButton({ picking = true }) { Text("Date: ${fmtDate(at)}") }
                OutlinedTextField(ref, { ref = it }, label = { Text("Complaint or job number") }, singleLine = true)
                OutlinedTextField(cost, { cost = it }, label = { Text("Cost") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
            }
        },
        confirmButton = { Button({ save(Claim(System.currentTimeMillis(), itemId, at, type, ref.trim(), notes.trim(), cost.trim())) }) { Text("Save") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
    if (picking) PickDate(at, { picking = false }) { at = it; picking = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDate(initial: Long, close: () -> Unit, picked: (Long) -> Unit) {
    // The picker works in UTC midnights; turn its answer into 9 am on that day here.
    val state = rememberDatePickerState(initialSelectedDateMillis = if (initial > 0) {
        Instant.ofEpochMilli(initial).atZone(java.time.ZoneId.systemDefault()).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    } else null)
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton({ state.selectedDateMillis?.let { picked(Radar.at9(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())) } ?: close() }) { Text("OK") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    ) { DatePicker(state) }
}

// ── Add and edit ─────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditScreen(start: Item, keys: Keys, cancel: () -> Unit, save: (Item) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(start) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    var months by remember { mutableStateOf("") }

    fun scan(file: File) {
        // Keep the photo with the item either way; read it if there's a key.
        draft = draft.copy(photo = file.path)
        val key = keys.gemini()?.first ?: run { error = "No Gemini key: set one in trove, then scan again. The photo is kept."; return }
        busy = true
        scope.launch {
            val jpeg = withContext(Dispatchers.IO) { Photos.jpeg(file, 2000) }
            runCatching { RadarAi.read(key, jpeg ?: ByteArray(0), draft) }
                .onSuccess { draft = it }
                .onFailure { error = (it as? Gemini.Failed)?.message ?: "Couldn't read it. Fill in the details yourself." }
            busy = false
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null && f.length() > 0) scan(f) else f?.delete()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { withContext(Dispatchers.IO) { Photos.keep(context, uri, "bill") }?.let { scan(it) } }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            CompanionHeader("radar", if (start.name.isBlank()) "Add something" else "Edit", { RadarMark() }) {
                IconButton(cancel) { Icon(Icons.Outlined.Close, "Close", tint = LocalFlow.current.muted) }
            }
        }
        item {
            Panel {
                Text("Scan to fill in", style = MaterialTheme.typography.titleMedium)
                Muted("A bill, invoice, warranty card or policy. Gemini reads the dates; the photo stays with the item.")
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GradientButton("Snap", { val (f, uri) = Photos.newCameraFile(context, "bill"); cameraFile = f; camera.launch(uri) }, Modifier.weight(1f), icon = Icons.Outlined.CameraAlt)
                    GlassButton("Gallery", { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f), icon = Icons.Outlined.Photo)
                }
                if (busy) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Muted("Reading…")
                }
                draft.photo?.let { Muted("Photo attached", Modifier.padding(top = 6.dp)) }
            }
        }
        item { TextBox("Name", draft.name) { v -> draft = draft.copy(name = v, group = if (start.name.isBlank()) Radar.guessGroup(v).let { g -> if (g == Group.OTHER) Group.HOME else g } else draft.group) } }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Group.entries.forEach { g -> Pill(g.label, draft.group == g, { draft = draft.copy(group = g) }, Modifier.padding(bottom = 6.dp)) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Warranty", draft.kind == "warranty", { draft = draft.copy(kind = "warranty") })
                Pill("Renewal", draft.kind == "renewal", { draft = draft.copy(kind = "renewal") })
            }
        }
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Muted("Bought"); Text(fmtDate(draft.purchaseMillis)) }
                    TextButton({ picking = "purchase" }) { Text("Set") }
                }
                if (draft.kind == "warranty") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LabeledField("Cover in months", months, Modifier.weight(1f), keyboard = androidx.compose.ui.text.input.KeyboardType.Number) { months = it.filter(Char::isDigit).take(3) }
                        TextButton(enabled = draft.purchaseMillis > 0 && months.isNotBlank(), onClick = {
                            draft = draft.copy(endsMillis = Radar.endFrom(draft.purchaseMillis, months.toInt()))
                        }) { Text("Work out end") }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = LocalFlow.current.divider)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Muted(if (draft.kind == "warranty") "Warranty ends" else "Expires"); Text(fmtDate(draft.endsMillis), style = MaterialTheme.typography.titleMedium) }
                    TextButton({ picking = "ends" }) { Text("Set") }
                }
            }
        }
        item { TextBox("Brand", draft.brand) { draft = draft.copy(brand = it) } }
        item { TextBox("Model", draft.model) { draft = draft.copy(model = it) } }
        item { TextBox("Serial, IMEI or policy number", draft.serial) { draft = draft.copy(serial = it) } }
        item { TextBox("Seller, dealer or insurer", draft.seller) { draft = draft.copy(seller = it) } }
        item { TextBox("Price", draft.price) { draft = draft.copy(price = it) } }
        item { TextBox("Service phone, email or site", draft.serviceContact) { draft = draft.copy(serviceContact = it) } }
        item { TextBox("Notes", draft.notes, single = false) { draft = draft.copy(notes = it) } }
        item {
            GradientButton(
                "Save", enabled = draft.name.isNotBlank() && !busy,
                onClick = { save(draft.copy(name = draft.name.trim())) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
    }
    picking?.let { which ->
        PickDate(if (which == "ends") draft.endsMillis else draft.purchaseMillis, { picking = null }) {
            draft = if (which == "ends") draft.copy(endsMillis = it) else draft.copy(purchaseMillis = it)
            picking = null
        }
    }
    error?.let { e -> AlertDialog(onDismissRequest = { error = null }, confirmButton = { TextButton({ error = null }) { Text("OK") } }, text = { Text(e) }) }
}

@Composable
private fun TextBox(label: String, value: String, single: Boolean = true, onChange: (String) -> Unit) {
    LabeledField(label, value, Modifier.fillMaxWidth(), singleLine = single, onChange = onChange)
}

// ── Settings: this app's own Gemini key and look ─────────────────────────────────────────

@Composable
private fun SettingsScreen(keys: Keys, link: TroveLink, back: () -> Unit) {
    val fromTrove = remember { keys.gemini()?.second == "trove" }
    var own by remember { mutableStateOf(keys.ownGemini) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            CompanionHeader("radar", "Settings", { RadarMark() }) {
                IconButton(back) { Icon(Icons.Outlined.Close, "Close", tint = LocalFlow.current.muted) }
            }
        }
        item { SectionTitle("Gemini") }
        item {
            Panel {
                if (fromTrove) Muted("Using the Gemini key from trove. Add one here to use your own instead.")
                else Muted(if (link.available()) "trove has no Gemini key yet. Add one here to scan bills and cards." else "Add a Gemini key to scan bills and cards.")
                LabeledField("Gemini API key", own, Modifier.padding(top = 10.dp), secret = true) { own = it; keys.ownGemini = it }
            }
        }
        item { SectionTitle("Look") }
        item { LookPicker() }
        item { Spacer(Modifier.height(40.dp)) }
    }
}
