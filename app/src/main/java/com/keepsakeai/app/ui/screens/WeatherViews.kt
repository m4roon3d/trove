package com.keepsakeai.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepsakeai.app.context.DeviceContext
import com.keepsakeai.app.ui.MindSpaceViewModel
import com.keepsakeai.app.ui.components.GlassCard
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.Ts
import com.keepsakeai.app.weather.Day
import com.keepsakeai.app.weather.Hour
import com.keepsakeai.app.weather.Weather
import com.keepsakeai.app.weather.WeatherMath
import com.keepsakeai.app.weather.WeatherMath.Sky
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** The weather card at the top of home, in the app's theme: now and the next five days; tap for the day's details. */
@Composable
fun WeatherDashboard(viewModel: MindSpaceViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = LocalFlow.current
    val weather by viewModel.weather.collectAsState()
    val alerts by viewModel.weatherAlerts.collectAsState()
    val alertsOn by viewModel.weatherAlertsOn.collectAsState()
    var canLocate by remember { mutableStateOf(DeviceContext.hasLocationPermission(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        canLocate = DeviceContext.hasLocationPermission(context)
        if (canLocate) viewModel.refreshWeather(force = true)
    }
    LaunchedEffect(canLocate) { if (canLocate) viewModel.refreshWeather() }

    val w = weather
    if (w == null) {
        GlassCard(modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WbCloudy, null, tint = Flow.Indigo, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(Gap.s))
                Text(if (canLocate) "Getting the weather…" else "Weather where you are", fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f))
                if (!canLocate) Text(
                    "allow location", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = Flow.Indigo,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }.padding(Gap.xs)
                )
            }
        }
        return
    }

    val sky = WeatherMath.sky(w.now.code)
    val today = w.days.firstOrNull()
    var open by remember { mutableStateOf(false) }
    GlassCard(modifier.fillMaxWidth(), onClick = { open = !open }) {
        // Where you are, first: the place the weather is for.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = Gap.s)) {
            Icon(Icons.Rounded.LocationOn, null, tint = Flow.Indigo, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                w.place ?: "Finding where you are…", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            Text(w.liveAt?.let { "live · " + clock(it) } ?: ("updated " + clock(w.fetchedAt)), fontSize = Ts.caption, color = c.muted)
        }
        // Now: icon, temperature and condition; air quality on the right.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Flow.Indigo.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon(sky, w.now.isDay), WeatherMath.label(w.now.code), tint = Flow.Indigo, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(Gap.m))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${w.now.temp.roundToInt()}°", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = c.text, lineHeight = 28.sp)
                    Spacer(Modifier.width(Gap.s))
                    Text(WeatherMath.label(w.now.code), fontSize = Ts.body, color = c.text, modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
                }
                Text(
                    listOfNotNull(today?.let { "H ${it.max.roundToInt()}°  L ${it.min.roundToInt()}°" }, "feels ${w.now.feels.roundToInt()}°")
                        .joinToString(" · "),
                    fontSize = Ts.meta, color = c.muted, maxLines = 1
                )
            }
            w.air?.let { a ->
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(aqiColor(a.aqi).copy(alpha = 0.16f)).padding(horizontal = Gap.s, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(aqiColor(a.aqi)))
                    Spacer(Modifier.width(4.dp))
                    Text("AQI ${a.aqi}", fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = c.text)
                }
            }
        }

        // Alerts, if any.
        alerts.take(2).forEach { a ->
            Row(
                Modifier.padding(top = Gap.s).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background((if (a.severe) Flow.Rose else Flow.Amber).copy(alpha = 0.12f)).padding(horizontal = Gap.s, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (a.severe) Icons.Rounded.Thunderstorm else Icons.Rounded.Umbrella, null, tint = if (a.severe) Flow.Rose else Flow.Amber, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(a.title, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = if (open) 3 else 1)
            }
        }

        // Next five days, side by side.
        if (w.days.size > 1) {
            Row(Modifier.padding(top = Gap.m)) {
                w.days.drop(1).take(5).forEach { d ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(d.date.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)).lowercase(), fontSize = Ts.caption, color = c.muted)
                        Icon(icon(WeatherMath.sky(d.code), true), WeatherMath.label(d.code), tint = Flow.Indigo, modifier = Modifier.padding(vertical = 2.dp).size(18.dp))
                        Text("${d.max.roundToInt()}° ${d.min.roundToInt()}°", fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = c.text)
                        Text(d.rainChance?.takeIf { it >= 20 }?.let { "$it%" } ?: " ", fontSize = Ts.caption, color = Flow.Sky)
                    }
                }
            }
        }

        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs), modifier = Modifier.padding(top = Gap.m)) {
                Stat(Icons.Rounded.WaterDrop, "${w.now.humidity}%", "humidity", Modifier.weight(1f))
                Stat(Icons.Rounded.Air, "${w.now.wind.roundToInt()} km/h", WeatherMath.compass(w.now.windDir), Modifier.weight(1f))
                Stat(Icons.Rounded.WbSunny, today?.uv?.let { "UV ${it.roundToInt()}" } ?: "UV –", today?.uv?.let { WeatherMath.uvLabel(it) } ?: "", Modifier.weight(1f))
                Stat(null, w.air?.let { "AQI ${it.aqi}" } ?: "AQI –", w.air?.label ?: "", Modifier.weight(1f), dot = w.air?.let { aqiColor(it.aqi) })
            }
            if (w.hours.size >= 6) {
                Spacer(Modifier.size(Gap.m))
                HourChart(w.hours)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Gap.s)) {
                Icon(Icons.Rounded.WbTwilight, null, tint = c.muted, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(Gap.xs))
                Text(
                    listOfNotNull(
                        today?.sunrise?.let { "sunrise " + it.format(hm).lowercase() }, today?.sunset?.let { "sunset " + it.format(hm).lowercase() },
                        w.air?.pm25?.let { "PM2.5 ${it.roundToInt()}" },
                    ).joinToString(" · "),
                    fontSize = Ts.caption, color = c.muted
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Gap.s)) {
                Text("rain & severe weather alerts", fontSize = Ts.meta, color = c.text, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = alertsOn, onCheckedChange = { viewModel.setWeatherAlerts(it) })
            }
            val summaryOn by viewModel.weatherSummaryOn.collectAsState()
            val summaryHour by viewModel.weatherSummaryHour.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("morning weather note", fontSize = Ts.meta, color = c.text, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = summaryOn, onCheckedChange = { viewModel.setWeatherSummary(it) })
            }
            if (summaryOn) Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs)) {
                listOf(6, 7, 8, 9).forEach { h ->
                    com.keepsakeai.app.ui.components.Pill("$h am", summaryHour == h, { viewModel.setWeatherSummary(true, h) })
                }
            }
            Text(
                (if (w.liveAt != null) "now: WeatherAPI.com · " else "") + "forecast: ECMWF via Open-Meteo · air: Copernicus CAMS (India AQI) · official alerts: NDMA Sachet",
                fontSize = Ts.caption, color = c.muted.copy(alpha = 0.7f), modifier = Modifier.padding(top = Gap.xs)
            )
        }
    }
}

@Composable
private fun Stat(icon: ImageVector?, value: String, label: String, modifier: Modifier, dot: Color? = null) {
    val c = LocalFlow.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(c.glass).padding(horizontal = Gap.s, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            else if (icon != null) Icon(icon, null, tint = Flow.Indigo, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(value, fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1)
        }
        Text(label, fontSize = Ts.caption, color = c.muted, maxLines = 1)
    }
}

@Composable
private fun HourChart(hours: List<Hour>) {
    val c = LocalFlow.current
    val line = Flow.Indigo
    val bars = Flow.Sky
    val temps = hours.map { it.temp }
    val lo = temps.min()
    val hi = temps.max().coerceAtLeast(lo + 1)
    Column {
        Text("next 24 hours", fontSize = Ts.caption, color = c.muted)
        Canvas(Modifier.fillMaxWidth().height(48.dp).padding(top = 4.dp)) {
            val n = hours.size
            val step = size.width / (n - 1)
            val top = 8f
            val bottom = size.height - 4f
            hours.forEachIndexed { i, h ->
                val p = (h.rainChance ?: 0) / 100f
                if (p > 0.05f) {
                    val bh = (size.height * 0.5f) * p
                    drawRoundRect(bars.copy(alpha = 0.35f), topLeft = Offset(i * step - step * 0.3f, size.height - bh), size = Size(step * 0.6f, bh), cornerRadius = CornerRadius(3f, 3f))
                }
            }
            fun y(t: Double) = (bottom - (bottom - top) * ((t - lo) / (hi - lo))).toFloat()
            val path = Path()
            hours.forEachIndexed { i, h -> if (i == 0) path.moveTo(0f, y(h.temp)) else path.lineTo(i * step, y(h.temp)) }
            drawPath(path, line, style = Stroke(width = 3f, cap = StrokeCap.Round))
            drawCircle(line, 5f, Offset(0f, y(hours.first().temp)))
        }
        Row(Modifier.fillMaxWidth()) {
            hours.filterIndexed { i, _ -> i % 6 == 0 }.forEach { h ->
                Text(
                    "${h.time.format(DateTimeFormatter.ofPattern("ha", Locale.ENGLISH)).lowercase()} ${h.temp.roundToInt()}°",
                    fontSize = Ts.caption, color = c.muted, modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private val hm = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

private fun clock(ms: Long) = java.text.SimpleDateFormat("h:mm a", Locale.ENGLISH).format(java.util.Date(ms)).lowercase()

private fun icon(sky: Sky, day: Boolean): ImageVector = when (sky) {
    Sky.CLEAR -> if (day) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay
    Sky.PARTLY -> if (day) Icons.Rounded.WbCloudy else Icons.Rounded.NightsStay
    Sky.CLOUDY -> Icons.Rounded.Cloud
    Sky.FOG -> Icons.Rounded.Dehaze
    Sky.DRIZZLE -> Icons.Rounded.Grain
    Sky.RAIN, Sky.HEAVY_RAIN -> Icons.Rounded.Umbrella
    Sky.STORM -> Icons.Rounded.Thunderstorm
    Sky.SNOW -> Icons.Rounded.AcUnit
}

private fun aqiColor(aqi: Int) = when {
    aqi <= 50 -> Color(0xFF34C759)
    aqi <= 100 -> Color(0xFFB8E04A)
    aqi <= 200 -> Color(0xFFFFCC00)
    aqi <= 300 -> Color(0xFFFF9500)
    aqi <= 400 -> Color(0xFFFF3B30)
    else -> Color(0xFF8E1B1B)
}

/** "Arriving": parcels out for delivery or due today/tomorrow, and ones delivered today. Nothing shows when there are none. */
@Composable
fun DeliveriesCard(viewModel: MindSpaceViewModel) {
    val c = LocalFlow.current
    val list by viewModel.deliveries.collectAsState()
    if (list.isEmpty()) return
    val today = java.time.LocalDate.now()
    GlassCard(Modifier.fillMaxWidth()) {
        Text("📦 arriving", fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = c.text)
        list.take(4).forEach { d ->
            val status = when (d.stage) {
                com.keepsakeai.app.capture.Deliveries.Stage.DELIVERED -> "delivered"
                com.keepsakeai.app.capture.Deliveries.Stage.OUT_FOR_DELIVERY -> "out for delivery"
                else -> if (d.eta == today) "today" else "tomorrow"
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Gap.xs)) {
                Text(
                    d.shop + (d.item?.let { " · $it" } ?: ""), fontSize = Ts.meta, color = c.text, modifier = Modifier.weight(1f), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Text(
                    status, fontSize = Ts.caption, fontWeight = FontWeight.SemiBold,
                    color = if (d.stage == com.keepsakeai.app.capture.Deliveries.Stage.DELIVERED) Flow.Emerald else Flow.Indigo
                )
            }
        }
    }
}
