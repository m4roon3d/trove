package com.keepsakeai.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.maps.Directions
import com.keepsakeai.app.travel.Trips
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.FlowHeader
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.LogoMark
import com.keepsakeai.app.ui.components.MarkGlyph
import com.keepsakeai.app.ui.components.MemoryCover
import com.keepsakeai.app.ui.theme.Display
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private fun rupees(v: Double) = "₹" + String.format(Locale.US, "%,.0f", v)

/** Trip mode: one page for a trip, from the countdown to what it cost. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripScreen(viewModel: MindSpaceViewModel, memoryId: Long, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val memories by viewModel.allMemories.collectAsState()
    val expenses by viewModel.expenses.collectAsState()
    val m = memories.firstOrNull { it.id == memoryId }
    var datesVersion by remember { mutableStateOf(0) }
    val trip = remember(m, datesVersion) { m?.let { Trips.tripFor(context, it) } }
    var pickDates by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    LazyColumn(modifier, contentPadding = PaddingValues(Gap.l), verticalArrangement = Arrangement.spacedBy(Gap.m)) {
        item {
            FlowHeader(
                eyebrow = "trip mode",
                title = (trip?.destination ?: "trip") + " ",
                gradientSuffix = "trip",
                joinSuffix = true,
                leading = { LogoMark(size = 46.dp, glyph = MarkGlyph.ORBIT) }
            ) { GlassButton("close", onClick = onClose, icon = Icons.Rounded.Close) }
        }
        if (m == null || trip == null) {
            item { Text("This trip's card is gone.", color = c.muted) }
            return@LazyColumn
        }

        // Cover and countdown
        item { MemoryCover(m, Flow.Indigo to Flow.Sky, photoHeight = 200.dp, drawnHeight = 90.dp, corner = 22.dp) }
        item {
            GlassCard(Modifier.fillMaxWidth(), onClick = { pickDates = true }) {
                val s = Trips.status(trip, today)
                Text(
                    when (s) {
                        is Trips.Status.NoDates -> "When are you going?"
                        is Trips.Status.Ahead -> if (s.daysToGo == 1L) "Tomorrow!" else "In ${s.daysToGo} days"
                        is Trips.Status.OnTrip -> "Day ${s.day} of ${s.of}"
                        is Trips.Status.Done -> "Back home"
                    },
                    fontFamily = Display, fontSize = Ts.screen, fontWeight = FontWeight.Bold, color = c.text
                )
                Text(
                    if (trip.start != null && trip.end != null) "${trip.start.format(dayFmt)} to ${trip.end.format(dayFmt)} · tap to change"
                    else "Tap to set your dates: they drive the countdown, each morning's plan and the trip's spends.",
                    fontSize = Ts.meta, color = c.muted
                )
            }
        }

        // Today, on the trip
        val s = Trips.status(trip, today)
        val spots = CoverPhotos.tripSpots(m)
        if (s is Trips.Status.OnTrip) item {
            val todays = Trips.forDay(spots, s.day, s.of)
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Today", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                if (todays.isEmpty()) Text("Nothing planned. Enjoy it.", fontSize = Ts.meta, color = c.muted)
                todays.forEach { sp ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Gap.s)) {
                        Text(sp.name, fontSize = Ts.body, color = c.text, modifier = Modifier.weight(1f))
                        GlassButton("directions", onClick = { Directions.open(context, "${sp.name}, ${trip.destination}") })
                    }
                }
            }
        }

        // The plan, day by day
        if (spots.isNotEmpty() && trip.days > 0) item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Day by day", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                (1..trip.days).forEach { d ->
                    val list = Trips.forDay(spots, d, trip.days)
                    if (list.isNotEmpty()) {
                        Text(
                            "Day $d · ${trip.start!!.plusDays((d - 1).toLong()).format(dayFmt)}",
                            fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo, modifier = Modifier.padding(top = Gap.s)
                        )
                        Text(list.joinToString(" · ") { it.name }, fontSize = Ts.body, color = c.text)
                    }
                }
            }
        }
        item { GlassButton("open the full plan", onClick = { viewModel.openMemory(m.id) }, modifier = Modifier.fillMaxWidth()) }

        // Packing
        item { PackingCard(context, trip) }

        // Bookings and notes
        val bookings = Trips.bookings(memories, trip)
        if (bookings.isNotEmpty()) item {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Bookings and notes", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                bookings.forEach { b ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { viewModel.openMemory(b.id) }.padding(vertical = Gap.s)) {
                        Text(b.title, fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text)
                        Text(b.aiSummary.replace("\n", " ").take(100), fontSize = Ts.meta, color = c.muted, maxLines = 2)
                    }
                }
            }
        }

        // The destination's forecast for the trip's days, and what to pack for it.
        if (trip.start != null && trip.end != null && !today.isAfter(trip.end)) item { TripWeatherCard(context, trip) }

        // Photos from the trip, from the phone, once it has started.
        val tripStart = trip.start
        val tripEnd = trip.end ?: trip.start
        if (tripStart != null && tripEnd != null && !today.isBefore(tripStart)) item { TripPhotosCard(viewModel, tripStart, tripEnd) }

        // What it cost
        val spent = Trips.spends(expenses, trip)
        if (trip.start != null && !today.isBefore(trip.start)) item {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Trip spends", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.weight(1f))
                    Text(rupees(spent.sumOf { it.amount }), fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
                }
                if (spent.isEmpty()) Text("Nothing spent yet.", fontSize = Ts.meta, color = c.muted)
                spent.groupBy { it.category }.entries.sortedByDescending { e -> e.value.sumOf { it.amount } }.forEach { (cat, list) ->
                    Row(Modifier.padding(top = Gap.s)) {
                        Text(cat, fontSize = Ts.body, color = c.text, modifier = Modifier.weight(1f))
                        Text("${list.size}× · ${rupees(list.sumOf { it.amount })}", fontSize = Ts.meta, color = c.muted)
                    }
                }
            }
        }
    }

    if (pickDates && trip != null) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = trip.start?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            initialSelectedEndDateMillis = trip.end?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        AlertDialog(
            onDismissRequest = { pickDates = false },
            confirmButton = {
                TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                    val a = Instant.ofEpochMilli(state.selectedStartDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate()
                    val b = state.selectedEndDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: a
                    Trips.setDates(context, trip.memoryId, a, b)
                    datesVersion++
                    pickDates = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { pickDates = false }) { Text("Cancel") } },
            text = { DateRangePicker(state, modifier = Modifier.height(460.dp), title = null, headline = null, showModeToggle = false) }
        )
    }
}

/** A packing list: suggested once by the AI for the place and month (or a sensible default), then yours to tick. */
@Composable
private fun PackingCard(context: android.content.Context, trip: Trips.Trip) {
    val c = LocalFlow.current
    val app = context.applicationContext as com.keepsakeai.app.MindSpaceApp
    var items by remember(trip.memoryId) { mutableStateOf(Trips.packing(context, trip.memoryId)) }
    LaunchedEffect(trip.memoryId) {
        if (items == null) {
            val month = trip.start?.month?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
            val list = runCatching { app.mindPilotClient.intentLookup("packing", trip.destination, null, month) }.getOrNull()
                ?.let { Trips.lines(it) }?.takeIf { it.size >= 4 }
                ?: Trips.defaultPacking(trip.destination, hills = false)
            val made = list.map { Trips.PackItem(it, false) }
            Trips.savePacking(context, trip.memoryId, made)
            items = made
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        val list = items.orEmpty()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Luggage, null, tint = Flow.Indigo, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(Gap.s))
            Text("Packing", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.weight(1f))
            if (list.isNotEmpty()) Text("${list.count { it.done }} of ${list.size}", fontSize = Ts.meta, color = c.muted)
        }
        if (items == null) Text("Making a list for ${trip.destination}…", fontSize = Ts.meta, color = c.muted)
        list.forEachIndexed { i, p ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    val next = list.toMutableList().also { it[i] = p.copy(done = !p.done) }
                    Trips.savePacking(context, trip.memoryId, next)
                    items = next
                }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (p.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, null, tint = if (p.done) Flow.Sky else c.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(Gap.s))
                Text(p.text, fontSize = Ts.body, color = if (p.done) c.muted else c.text)
            }
        }
    }
}

/** Home: an upcoming or current trip, tap for trip mode. */
@Composable
fun TripHomeCard(viewModel: MindSpaceViewModel, modifier: Modifier = Modifier) {
    val c = LocalFlow.current
    val context = LocalContext.current
    val memories by viewModel.allMemories.collectAsState()
    val today = LocalDate.now()
    val trips = remember(memories) { memories.mapNotNull { Trips.tripFor(context, it) } }
    val shown = trips.mapNotNull { t -> Trips.status(t, today).let { s -> if (s is Trips.Status.OnTrip || (s is Trips.Status.Ahead && s.daysToGo <= 45)) t to s else null } }
        .minByOrNull { (t, _) -> t.start ?: today } ?: return
    val (t, s) = shown
    GlassCard(modifier.fillMaxWidth(), onClick = { viewModel.overlay.value = "trip:${t.memoryId}" }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Flow.Indigo.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Luggage, null, tint = Flow.Indigo)
            }
            Spacer(Modifier.size(Gap.m))
            Column(Modifier.weight(1f)) {
                Text(
                    when (s) {
                        is Trips.Status.OnTrip -> "Day ${s.day} in ${t.destination}"
                        is Trips.Status.Ahead -> if (s.daysToGo == 1L) "${t.destination} tomorrow" else "${t.destination} in ${s.daysToGo} days"
                        else -> t.destination
                    },
                    fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text
                )
                Text("trip mode: plan, packing, bookings and spends", fontSize = Ts.meta, color = c.muted)
            }
        }
    }
}


@Composable
private fun TripWeatherCard(context: android.content.Context, trip: Trips.Trip) {
    val c = LocalFlow.current
    val start = trip.start ?: return
    val end = trip.end ?: return
    var w by remember(trip.memoryId) { mutableStateOf<com.keepsakeai.app.weather.Weather?>(null) }
    LaunchedEffect(trip.memoryId) { w = com.keepsakeai.app.weather.WeatherRepo.forecastFor(context, trip.destination) }
    val daysToGo = java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), start)
    GlassCard(Modifier.fillMaxWidth()) {
        Text("Weather in ${trip.destination}", fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text)
        val days = w?.let { com.keepsakeai.app.weather.TripWeather.tripDays(it, start, end) }.orEmpty()
        if (days.isEmpty()) {
            Text(
                if (daysToGo > 15) "The forecast appears about two weeks before you go." else "Fetching the forecast…",
                fontSize = Ts.meta, color = c.muted, modifier = Modifier.padding(top = Gap.xs)
            )
        } else {
            Row(Modifier.padding(top = Gap.s)) {
                days.take(7).forEach { d ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(d.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.ENGLISH)).lowercase(), fontSize = Ts.caption, color = c.muted)
                        Text(com.keepsakeai.app.widget.WidgetLook.emoji(d.code, true), fontSize = Ts.title)
                        Text("${kotlin.math.round(d.max).toInt()}° ${kotlin.math.round(d.min).toInt()}°", fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = c.text)
                        Text(d.rainChance?.takeIf { it >= 20 }?.let { "$it%" } ?: " ", fontSize = Ts.caption, color = Flow.Sky)
                    }
                }
            }
            val pack = com.keepsakeai.app.weather.TripWeather.packing(days)
            if (pack.isNotEmpty()) {
                Text("pack", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.muted, modifier = Modifier.padding(top = Gap.m))
                pack.forEach { Text("• $it", fontSize = Ts.body, color = c.text, modifier = Modifier.padding(top = 2.dp)) }
            }
        }
    }
}
