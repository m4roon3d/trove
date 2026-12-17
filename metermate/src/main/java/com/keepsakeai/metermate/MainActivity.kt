package com.keepsakeai.metermate

import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.keepsakeai.core.Gemini
import com.keepsakeai.core.Keys
import com.keepsakeai.core.Look
import com.keepsakeai.core.LookTheme
import com.keepsakeai.core.Muted
import com.keepsakeai.core.Panel
import com.keepsakeai.core.Photos
import com.keepsakeai.core.SectionTitle
import com.keepsakeai.core.TroveStrip
import com.keepsakeai.core.CompanionHeader
import com.keepsakeai.core.LabeledField
import com.keepsakeai.app.ui.components.FillBar
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.components.GradientCard
import com.keepsakeai.core.MeterMark
import com.keepsakeai.core.LookPicker
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.outlined.PhotoLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MeterWatch.schedule(this)
        // Fresh trove card on every open (a new cycle, trove installed since, a dismissed card).
        lifecycleScope.launch(Dispatchers.IO) { MeterWatch.sync(applicationContext) }
        setContent { LookTheme(defaultPalette = "chai") { MeterApp() } }
    }
}

private val dayFmt = SimpleDateFormat("d MMM", Locale.ENGLISH)
private val dateFmt = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH)
private fun rupees(x: Double) = "₹" + "%,d".format(x.roundToInt())

/** A reading waiting for you to check it: Gemini's value (or blank when typed) and its note. */
private data class Pending(val kwh: String, val note: String, val photo: String?, val at: Long = System.currentTimeMillis())

@Composable
private fun MeterApp() {
    val context = LocalContext.current
    val store = remember { MeterStore(context) }
    val link = remember { MeterWatch.link(context) }
    val keys = remember { Keys(context, link) }
    val scope = rememberCoroutineScope()

    var plan by remember { mutableStateOf(store.plan) }
    var readings by remember { mutableStateOf(store.readings()) }
    var setup by remember { mutableStateOf(!store.plan.ready) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var cameraFile by remember { mutableStateOf<File?>(null) }

    fun reload() { plan = store.plan; readings = store.readings(); scope.launch(Dispatchers.IO) { MeterWatch.sync(context) } }

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }

    fun readPhoto(file: File) {
        val key = keys.gemini()?.first
        if (key == null) { pending = Pending("", "No Gemini key yet: type the kWh, or add a key in Setup.", file.path); return }
        busy = "Reading your meter…"
        scope.launch {
            val jpeg = withContext(Dispatchers.IO) { Photos.jpeg(file) }
            val res = runCatching { MeterAi.readMeter(key, jpeg ?: ByteArray(0)) }
            busy = null
            res.onSuccess { pending = Pending(it.kwh?.let(MeterMath::fmt).orEmpty(), it.note.ifBlank { if (it.sure) "" else "Check the digits." }, file.path) }
                .onFailure { pending = Pending("", (it as? Gemini.Failed)?.message ?: "Couldn't read it. Type the kWh.", file.path) }
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null && f.length() > 0) readPhoto(f) else f?.delete()
    }
    fun snap() {
        val (f, uri) = Photos.newCameraFile(context, "meter")
        cameraFile = f
        camera.launch(uri)
    }

    BackHandler(enabled = setup && plan.ready) { setup = false }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (setup) {
            SetupScreen(
                plan = plan, keys = keys, link = link,
                onBusy = { busy = it }, onError = { error = it },
                onSave = { p, newStart -> store.plan = p; newStart?.let { (kwh, at) -> store.newCycle(kwh, at) }; reload(); setup = false },
                onCancel = { setup = false }.takeIf { plan.ready },
            )
        } else {
            HomeScreen(
                plan = plan, readings = readings, link = link,
                onSnap = ::snap, onType = { pending = Pending("", "", null) },
                onSetup = { setup = true },
                onDelete = { store.remove(it.id); reload() },
            )
        }

        busy?.let { msg ->
            AlertDialog(onDismissRequest = {}, confirmButton = {}, text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp); Text(msg)
                }
            })
        }
        error?.let { e -> AlertDialog(onDismissRequest = { error = null }, confirmButton = { TextButton({ error = null }) { Text("OK") } }, text = { Text(e) }) }

        pending?.let { p ->
            var text by remember(p) { mutableStateOf(p.kwh) }
            val value = text.replace(",", "").toDoubleOrNull()
            val warning = value?.let { MeterMath.looksWrong(it, readings, p.at) }
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text(if (p.photo != null) "Is this right?" else "Type the reading") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            text, { text = it }, label = { Text("kWh on the meter") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        if (p.note.isNotBlank()) Muted(p.note)
                        warning?.let { Text(it, color = Look.warn, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = {
                    Button(enabled = value != null, onClick = {
                        store.add(Reading(p.at, p.at, value!!, p.photo)); pending = null; reload()
                    }) { Text("Save") }
                },
                dismissButton = { TextButton({ p.photo?.let { File(it).delete() }; pending = null }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun HomeScreen(
    plan: Plan, readings: List<Reading>, link: com.keepsakeai.core.TroveLink,
    onSnap: () -> Unit, onType: () -> Unit, onSetup: () -> Unit, onDelete: (Reading) -> Unit,
) {
    val now = System.currentTimeMillis()
    val c = MeterMath.cycle(readings, plan, now)
    var confirmDelete by remember { mutableStateOf<Reading?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            CompanionHeader("bill cycle ${dayFmt.format(Date(plan.startMillis))} to ${dayFmt.format(Date(c.endMillis))}", "Meter Mate", { MeterMark() }) {
                IconButton(onSetup) { Icon(Icons.Outlined.Settings, "Setup", tint = LocalFlow.current.muted) }
            }
            TroveStrip(link, "Linked with trove: warnings show on your trove Home.", "Install trove to see warnings in its feed.")
        }
        item { CycleCard(plan, c) }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientButton("Snap meter", onSnap, Modifier.weight(1f), icon = Icons.Outlined.CameraAlt)
                GlassButton("Type it", onType, Modifier.weight(1f), icon = Icons.Outlined.Edit)
            }
        }
        val daily = MeterMath.daily(readings).takeLast(20)
        if (daily.size >= 2) {
            item { SectionTitle("Units a day") }
            item { Panel { DailyChart(daily, plan); Muted(if (plan.inScheme) "Each bar is the average between two readings. The line is the pace that keeps the bill free." else "Each bar is the average between two readings.") } }
        }
        item { SectionTitle("Readings") }
        if (readings.isEmpty()) item { Muted("Snap the meter every few days. The estimate gets sharper with each reading.") }
        items(readings.reversed().take(30), key = { it.id }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${MeterMath.fmt(r.kwh)} kWh", style = MaterialTheme.typography.titleMedium)
                    Muted(dateFmt.format(Date(r.atMillis)) + (if (r.atMillis == plan.startMillis) " · bill reading" else "") + (if (r.photo != null) " · photo" else ""))
                }
                IconButton({ confirmDelete = r }) { Icon(Icons.Outlined.Delete, "Delete", tint = LocalFlow.current.muted) }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
    confirmDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            text = { Text("Delete the ${MeterMath.fmt(r.kwh)} kWh reading from ${dateFmt.format(Date(r.atMillis))}?") },
            confirmButton = { TextButton({ onDelete(r); r.photo?.let { File(it).delete() }; confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun CycleCard(plan: Plan, c: Cycle) {
    if (c.outlook == Outlook.NO_DATA) {
        Panel(Modifier.padding(top = 12.dp)) {
            Text("No reading this cycle yet", style = MaterialTheme.typography.titleLarge)
            Muted("Snap the meter to see where this bill is heading.")
        }
        return
    }
    val (label, tone) = when (c.outlook) {
        Outlook.FREE -> "On track for a free bill" to Look.good
        Outlook.CLOSE -> "Close to your free limit" to Look.warn
        Outlook.OVER_FREE -> "Over your free units" to Look.warn
        Outlook.LOSES_SCHEME -> "Past 200: whole bill payable" to Look.bad
        else -> "This cycle" to Color.White
    }
    val soft = Color.White.copy(alpha = 0.8f)
    // trove's money hero: the theme's own colours, deep to bright.
    GradientCard(Flow.spendGradient, Modifier.fillMaxWidth().padding(top = 14.dp), glow = Flow.spendGlow) {
        Row(
            Modifier.background(Color.White.copy(alpha = 0.18f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(tone, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(MeterMath.fmt(c.unitsSoFar.roundToInt().toDouble()), color = Color.White, style = MaterialTheme.typography.displayLarge)
            Text("  units so far · ${c.daysGone.roundToInt()} days in", color = soft, fontSize = Ts.meta, modifier = Modifier.padding(bottom = 6.dp))
        }
        if (plan.inScheme) {
            Spacer(Modifier.height(12.dp))
            FillBar((c.unitsSoFar / plan.freeUnits).toFloat().coerceIn(0f, 1f), Color.White)
            Text("${plan.freeUnits} free units under Gruha Jyothi", color = soft, fontSize = Ts.meta, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            Stat("Heading for", "${c.projected.roundToInt()} units", Modifier.weight(1f))
            Stat("Bill estimate", rupees(c.estimate), Modifier.weight(1f))
            Stat("Per day", "%.1f".format(c.perDay), Modifier.weight(1f))
        }
        c.budgetPerDay?.let {
            Spacer(Modifier.height(12.dp))
            Text("Keep to %.1f units a day for the next %d days to stay free.".format(it, c.daysLeft.roundToInt()), color = soft, fontSize = Ts.meta)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = Ts.meta)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun DailyChart(points: List<Pair<Long, Double>>, plan: Plan) {
    val bar = Flow.Indigo
    val line = Flow.Amber
    val max = maxOf(points.maxOf { it.second }, if (plan.inScheme) plan.freeUnits / plan.cycleDays.toDouble() else 0.0, 1.0)
    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(bottom = 8.dp)) {
        val w = size.width / points.size
        points.forEachIndexed { i, (_, v) ->
            val h = (v / max * size.height).toFloat()
            drawRoundRect(bar, Offset(i * w + w * 0.18f, size.height - h), Size(w * 0.64f, h), CornerRadius(6f, 6f))
        }
        if (plan.inScheme) {
            val y = (size.height - plan.freeUnits / plan.cycleDays.toDouble() / max * size.height).toFloat()
            drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f)
        }
    }
}

@Composable
private fun SetupScreen(
    plan: Plan, keys: Keys, link: com.keepsakeai.core.TroveLink,
    onBusy: (String?) -> Unit, onError: (String) -> Unit,
    onSave: (Plan, Pair<Double, Long>?) -> Unit, onCancel: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun f(x: Double) = if (x == 0.0) "" else MeterMath.fmt(x)
    var startReading by remember { mutableStateOf(f(plan.startReading)) }
    var startDate by remember { mutableStateOf(if (plan.startMillis > 0) plan.startMillis else 0L) }
    var units by remember { mutableStateOf("") }
    var energy by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf(if (plan.ratePerUnit > 0) "%.2f".format(plan.ratePerUnit) else "") }
    var fixed by remember { mutableStateOf(f(plan.fixedPerMonth)) }
    var other by remember { mutableStateOf(f(plan.otherPerMonth)) }
    var free by remember { mutableStateOf(if (plan.freeUnits > 0) plan.freeUnits.toString() else "") }
    var cycle by remember { mutableStateOf(plan.cycleDays.toString()) }
    var ownKey by remember { mutableStateOf(keys.ownGemini) }
    val keySource = remember { keys.gemini()?.second }
    var billFile by remember { mutableStateOf<File?>(null) }

    fun readBill(jpeg: ByteArray?) {
        val key = keys.gemini()?.first ?: ownKey.takeIf { it.isNotBlank() }
        if (key == null || jpeg == null) { onError(if (key == null) "Add a Gemini key below first, or fill the fields from your bill." else "Couldn't open that photo."); return }
        onBusy("Reading your bill…")
        scope.launch {
            val res = runCatching { MeterAi.readBill(key, jpeg) }
            onBusy(null)
            res.onSuccess { b ->
                b.presentReading?.let { startReading = MeterMath.fmt(it) }
                b.readingDate?.let { startDate = it }
                b.units?.let { units = MeterMath.fmt(it) }
                b.energyCharges?.let { energy = MeterMath.fmt(it) }
                if (b.units != null && b.energyCharges != null && b.units > 0) rate = "%.2f".format(b.energyCharges / b.units)
                b.fixedCharges?.let { fixed = MeterMath.fmt(it) }
                if (b.total != null && b.energyCharges != null) {
                    val rest = b.total - b.energyCharges - (b.fixedCharges ?: 0.0)
                    if (rest > 0) other = MeterMath.fmt(rest.roundToInt().toDouble())
                }
                b.freeUnits?.let { free = it.toString() }
            }.onFailure { onError((it as? Gemini.Failed)?.message ?: "Couldn't read the bill. Fill the fields in yourself.") }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = billFile
        if (ok && file != null) scope.launch { readBill(withContext(Dispatchers.IO) { Photos.jpeg(file, 2000) }); file.delete() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch { readBill(withContext(Dispatchers.IO) { Photos.jpeg(context, uri, 2000) }) }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            CompanionHeader("meter mate setup", "From your bill", { MeterMark() })
            Muted("Snap your latest BESCOM bill and Gemini fills this in. Each new bill starts a new cycle.")
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientButton("Snap bill", { val (file, uri) = Photos.newCameraFile(context, "bill"); billFile = file; camera.launch(uri) }, Modifier.weight(1f), icon = Icons.Outlined.Receipt)
                GlassButton("From gallery", { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f), icon = Icons.Outlined.PhotoLibrary)
            }
        }
        item { SectionTitle("Last bill") }
        item { Field("Meter reading on the bill (kWh)", startReading) { startReading = it } }
        item {
            Muted("Reading date: " + if (startDate > 0) dateFmt.format(Date(startDate)) else "today, unless the bill says otherwise")
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Units billed", units, Modifier.weight(1f)) {
                    units = it; val u = it.toDoubleOrNull(); val e = energy.toDoubleOrNull()
                    if (u != null && e != null && u > 0) rate = "%.2f".format(e / u)
                }
                Field("Energy charges ₹", energy, Modifier.weight(1f)) {
                    energy = it; val u = units.toDoubleOrNull(); val e = it.toDoubleOrNull()
                    if (u != null && e != null && u > 0) rate = "%.2f".format(e / u)
                }
            }
        }
        item { Field("Rate per unit ₹ (worked out from the two above)", rate) { rate = it } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Fixed charges ₹", fixed, Modifier.weight(1f)) { fixed = it }
                Field("Tax and other ₹", other, Modifier.weight(1f)) { other = it }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Gruha Jyothi free units", free, Modifier.weight(1f)) { free = it }
                Field("Days in a cycle", cycle, Modifier.weight(1f)) { cycle = it }
            }
            Muted("Free units: leave blank if you're not in the scheme. Your bill shows your entitlement.")
        }
        item { SectionTitle("Gemini") }
        item {
            Field("Gemini API key", ownKey) { ownKey = it }
            Muted(
                when {
                    ownKey.isNotBlank() -> "Meter Mate uses this key."
                    keySource == "trove" -> "Leave blank to use the key saved in trove."
                    else -> "Needed to read meter and bill photos."
                }
            )
        }
        item { SectionTitle("Look") }
        item { LookPicker() }
        item {
            Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                onCancel?.let { GlassButton("Cancel", it, Modifier.weight(1f)) }
                val reading = startReading.replace(",", "").toDoubleOrNull()
                val r = rate.toDoubleOrNull()
                GradientButton(
                    "Save",
                    enabled = reading != null && r != null && r > 0,
                    onClick = {
                        keys.ownGemini = ownKey
                        val at = if (startDate > 0) startDate else System.currentTimeMillis()
                        val newStart = if (reading != plan.startReading || at != plan.startMillis) reading!! to at else null
                        onSave(
                            plan.copy(
                                cycleDays = cycle.toIntOrNull()?.coerceIn(20, 70) ?: 30, ratePerUnit = r!!,
                                fixedPerMonth = fixed.toDoubleOrNull() ?: 0.0, otherPerMonth = other.toDoubleOrNull() ?: 0.0,
                                freeUnits = free.toIntOrNull()?.coerceIn(0, MeterMath.SCHEME_CAP) ?: 0,
                            ),
                            newStart,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) {
    LabeledField(label, value, modifier, keyboard = KeyboardType.Decimal, secret = label.contains("key", true), onChange = onChange)
}
