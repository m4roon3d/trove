package com.keepsakeai.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.keepsakeai.app.agenda.Agenda
import com.keepsakeai.app.calendar.CalendarReader
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.Pill
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import com.keepsakeai.app.weather.WeatherMath
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

private fun skyIcon(code: Int) = when (WeatherMath.sky(code)) {
    WeatherMath.Sky.CLEAR -> "☀️"; WeatherMath.Sky.PARTLY -> "⛅"; WeatherMath.Sky.CLOUDY -> "☁️"; WeatherMath.Sky.FOG -> "🌫️"
    WeatherMath.Sky.DRIZZLE -> "🌦️"; WeatherMath.Sky.RAIN -> "🌧️"; WeatherMath.Sky.HEAVY_RAIN -> "🌧️"; WeatherMath.Sky.STORM -> "⛈️"; WeatherMath.Sky.SNOW -> "❄️"
}

private fun clock(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFmt).lowercase(Locale.ENGLISH)

/** The agenda hub: a week strip, then each day with everything on it, calendar and trove together. */
fun LazyStaggeredGridScope.agendaItems(viewModel: MindSpaceViewModel) {
    item(key = "agenda_all", span = StaggeredGridItemSpan.FullLine) {
        val days by viewModel.agenda.collectAsState()
        LaunchedEffect(Unit) { viewModel.refreshCalendar(); viewModel.refreshAgenda() }
        var picked by remember { mutableStateOf<LocalDate?>(null) }
        val today = LocalDate.now()
        Column(verticalArrangement = Arrangement.spacedBy(Gap.m)) {
            WeekStrip(days.take(14), picked) { picked = if (picked == it) null else it }
            val shown = days.filter { d -> picked?.let { it == d.date } ?: (d.items.isNotEmpty() || d.date == today || d.trip != null) }
            if (shown.isEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Nothing on for the next two weeks.", fontSize = Ts.body, color = LocalFlow.current.muted)
                }
            }
            shown.forEach { d -> DayCard(viewModel, d, today) }
        }
    }
}

@Composable
private fun WeekStrip(days: List<Agenda.Day>, picked: LocalDate?, onPick: (LocalDate) -> Unit) {
    val c = LocalFlow.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Gap.xs)) {
        days.forEach { d ->
            val sel = d.date == picked
            Column(
                Modifier.width(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (sel) c.chipSelected else c.glass)
                    .border(1.dp, c.glassBorder, RoundedCornerShape(14.dp))
                    .clickable { onPick(d.date) }.padding(vertical = Gap.s),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val fg = if (sel) c.onChipSelected else c.text
                Text(d.date.dayOfWeek.name.take(1), fontSize = Ts.caption, color = if (sel) fg else c.muted)
                Text("${d.date.dayOfMonth}", fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = fg)
                Spacer(Modifier.height(3.dp))
                // Up to three dots for how full the day is; a ring when the evening is free.
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(minOf(3, d.busy)) { Box(Modifier.size(4.dp).clip(CircleShape).background(if (sel) fg else Flow.Indigo)) }
                    if (d.busy == 0) Box(Modifier.size(4.dp).clip(CircleShape).border(1.dp, if (sel) fg else c.muted, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun Box(modifier: Modifier) = androidx.compose.foundation.layout.Box(modifier)

@Composable
private fun DayCard(viewModel: MindSpaceViewModel, d: Agenda.Day, today: LocalDate) {
    val c = LocalFlow.current
    val context = LocalContext.current
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when (d.date) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.date.format(dayFmt) },
                    fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text
                )
                val subs = listOfNotNull(
                    d.date.format(dayFmt).takeIf { d.date == today || d.date == today.plusDays(1) },
                    d.trip?.let { "🧳 $it" },
                    "free evening".takeIf { d.freeEvening && d.date.dayOfWeek.value <= 5 },
                )
                if (subs.isNotEmpty()) Text(subs.joinToString(" · "), fontSize = Ts.meta, color = c.muted)
            }
            d.weather?.let { w ->
                Text("${skyIcon(w.code)} ${w.max.roundToInt()}° / ${w.min.roundToInt()}°" + (w.rainChance?.takeIf { it >= 40 }?.let { " · $it%" } ?: ""),
                    fontSize = Ts.meta, color = c.soft)
            }
        }
        if (d.items.isEmpty()) {
            Spacer(Modifier.height(Gap.s))
            Text("Nothing planned.", fontSize = Ts.meta, color = c.muted)
        }
        d.items.forEach { i ->
            Spacer(Modifier.height(Gap.s))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                    when {
                        i.link != null -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(i.link))) }
                        i.eventId != null -> runCatching { context.startActivity(CalendarReader.openIntent(i.eventId)) }
                        i.memoryId != null -> viewModel.openMemory(i.memoryId)
                    }
                }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(i.at?.let { clock(it) } ?: "all day", fontSize = Ts.caption, color = c.muted, modifier = Modifier.width(58.dp))
                Text(i.kind.icon, fontSize = Ts.body)
                Spacer(Modifier.width(Gap.s))
                Column(Modifier.weight(1f)) {
                    Text(i.title, fontSize = Ts.body, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (i.done) TextDecoration.LineThrough else null)
                    if (i.sub.isNotBlank()) Text(i.sub, fontSize = Ts.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (i.tickable) Text(
                    "done", fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { viewModel.agendaDone(i) }.padding(horizontal = Gap.s, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(Gap.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
            Pill("+ event", false, {
                val begin = d.date.atTime(if (d.date == today) maxOf(java.time.LocalTime.now().hour + 1, 9).coerceAtMost(21) else 10, 0)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 3_600_000L)
                    )
                }
            })
        }
    }
}
