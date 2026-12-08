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

private val white = Color.White
private val soft = Color.White.copy(alpha = 0.78f)
private val faint = Color.White.copy(alpha = 0.18f)

/** The weather dashboard at the top of home: now, the next 24 hours, the next five days, and the air. */
@Composable
fun WeatherDashboard(viewModel: MindSpaceViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val weather by viewModel.weather.collectAsState()
    var canLocate by remember { mutableStateOf(DeviceContext.hasLocationPermission(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        canLocate = DeviceContext.hasLocationPermission(context)
        if (canLocate) viewModel.refreshWeather(force = true)
    }
    LaunchedEffect(canLocate) { if (canLocate) viewModel.refreshWeather() }

    val w = weather
    if (w == null) {
        GlassCard(modifier.fillMaxWidth()) {
            val c = LocalFlow.current
            Text(if (canLocate) "Getting the weather…" else "Weather where you are", fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = c.text)
            if (!canLocate) {
                Text("Allow location to see conditions here and the next five days.", fontSize = Ts.meta, color = c.muted, modifier = Modifier.padding(top = Gap.xs))
                Spacer(Modifier.size(Gap.m))
                GradientButton("allow location", onClick = {
                    ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                })
            }
        }
        return
    }

    val sky = WeatherMath.sky(w.now.code)
    var open by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(skyBrush(sky, w.now.isDay))
            .clickable { open = !open }.padding(Gap.l)
    ) {
        // Where and when.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocationOn, null, tint = soft, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(w.place ?: "Here", fontSize = Ts.meta, color = soft, modifier = Modifier.weight(1f), maxLines = 1)
            Text("updated " + clock(w.fetchedAt), fontSize = Ts.caption, color = soft)
        }
        // Now.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Gap.s)) {
            Column(Modifier.weight(1f)) {
                Text("${w.now.temp.roundToInt()}°", fontSize = 64.sp, fontWeight = FontWeight.Light, color = white, lineHeight = 66.sp)
                Text(WeatherMath.label(w.now.code), fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = white)
                val today = w.days.firstOrNull()
                Text(
                    listOfNotNull("feels ${w.now.feels.roundToInt()}°", today?.let { "H ${it.max.roundToInt()}°  L ${it.min.roundToInt()}°" }).joinToString(" · "),
                    fontSize = Ts.meta, color = soft
                )
            }
            Icon(icon(sky, w.now.isDay), null, tint = white, modifier = Modifier.size(84.dp))
        }

        // Stats.
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.xs), modifier = Modifier.padding(top = Gap.m)) {
            val today = w.days.firstOrNull()
            Stat(Icons.Rounded.WaterDrop, "${w.now.humidity}%", "humidity", Modifier.weight(1f))
            Stat(Icons.Rounded.Air, "${w.now.wind.roundToInt()} km/h", WeatherMath.compass(w.now.windDir), Modifier.weight(1f))
            Stat(Icons.Rounded.WbSunny, today?.uv?.let { "UV ${it.roundToInt()}" } ?: "UV –", today?.uv?.let { WeatherMath.uvLabel(it) } ?: "", Modifier.weight(1f))
            val air = w.air
            Stat(null, air?.let { "AQI ${it.aqi}" } ?: "AQI –", air?.label ?: "", Modifier.weight(1f), dot = air?.let { aqiColor(it.aqi) })
        }

        // Next 24 hours: temperature line over rain-chance bars.
        if (w.hours.size >= 6) {
            Spacer(Modifier.size(Gap.m))
            HourChart(w.hours)
        }

        // Next five days.
        if (w.days.size > 1) {
            Spacer(Modifier.size(Gap.m))
            Days(w.days.drop(1).take(5), w.days)
        }

        if (open) {
            val today = w.days.firstOrNull()
            Spacer(Modifier.size(Gap.m))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WbTwilight, null, tint = soft, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(Gap.xs))
                Text(
                    listOfNotNull(
                        today?.sunrise?.let { "sunrise " + it.format(hm) }, today?.sunset?.let { "sunset " + it.format(hm) },
                        today?.let { if (it.rainMm >= 0.1) "rain today ${"%.1f".format(Locale.US, it.rainMm)} mm" else null },
                        w.air?.pm25?.let { "PM2.5 ${it.roundToInt()} µg/m³" },
                    ).joinToString(" · "),
                    fontSize = Ts.meta, color = soft
                )
            }
        }
        Text(
            "forecast: ECMWF via Open-Meteo · air: Copernicus CAMS, India AQI",
            fontSize = Ts.caption, color = soft.copy(alpha = 0.6f), modifier = Modifier.padding(top = Gap.s)
        )
    }
}

@Composable
private fun Stat(icon: ImageVector?, value: String, label: String, modifier: Modifier, dot: Color? = null) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(faint).padding(horizontal = Gap.s, vertical = Gap.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            else if (icon != null) Icon(icon, null, tint = soft, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(value, fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = white, maxLines = 1)
        }
        Text(label, fontSize = Ts.caption, color = soft, maxLines = 1)
    }
}

@Composable
private fun HourChart(hours: List<Hour>) {
    val temps = hours.map { it.temp }
    val lo = temps.min()
    val hi = temps.max().coerceAtLeast(lo + 1)
    Column {
        Text("next 24 hours", fontSize = Ts.caption, color = soft)
        Canvas(Modifier.fillMaxWidth().height(72.dp).padding(top = 4.dp)) {
            val n = hours.size
            val step = size.width / (n - 1)
            val top = 14f
            val bottom = size.height - 6f
            // Rain chances as soft bars along the bottom.
            hours.forEachIndexed { i, h ->
                val p = (h.rainChance ?: 0) / 100f
                if (p > 0.05f) {
                    val bh = (size.height * 0.45f) * p
                    drawRoundRect(
                        Color(0xFF9FD3FF).copy(alpha = 0.55f), topLeft = Offset(i * step - step * 0.3f, size.height - bh),
                        size = Size(step * 0.6f, bh), cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
            // Temperature line.
            fun y(t: Double) = (bottom - (bottom - top) * ((t - lo) / (hi - lo))).toFloat()
            val path = Path()
            hours.forEachIndexed { i, h -> if (i == 0) path.moveTo(0f, y(h.temp)) else path.lineTo(i * step, y(h.temp)) }
            drawPath(path, white, style = Stroke(width = 4f, cap = StrokeCap.Round))
            drawCircle(white, 7f, Offset(0f, y(hours.first().temp)))
        }
        // Labels every 6 hours.
        Row(Modifier.fillMaxWidth()) {
            hours.filterIndexed { i, _ -> i % 6 == 0 }.forEach { h ->
                Column(Modifier.weight(1f)) {
                    Text("${h.temp.roundToInt()}°", fontSize = Ts.caption, fontWeight = FontWeight.SemiBold, color = white)
                    Text(h.time.format(DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)).lowercase(), fontSize = Ts.caption, color = soft)
                }
            }
        }
    }
}

@Composable
private fun Days(days: List<Day>, all: List<Day>) {
    val lo = all.minOf { it.min }
    val hi = all.maxOf { it.max }.coerceAtLeast(lo + 1)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("next 5 days", fontSize = Ts.caption, color = soft)
        days.forEach { d ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.date.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)).lowercase(), fontSize = Ts.meta, color = white, modifier = Modifier.width(40.dp))
                Icon(icon(WeatherMath.sky(d.code), true), WeatherMath.label(d.code), tint = white, modifier = Modifier.size(20.dp))
                Text(
                    d.rainChance?.takeIf { it >= 20 }?.let { "$it%" } ?: "", fontSize = Ts.caption, color = Color(0xFFBFE4FF),
                    modifier = Modifier.width(40.dp).padding(start = 6.dp)
                )
                Text("${d.min.roundToInt()}°", fontSize = Ts.meta, color = soft, modifier = Modifier.width(32.dp))
                // Each day's range on the week's scale.
                Canvas(Modifier.weight(1f).height(8.dp)) {
                    val r = size.height / 2
                    drawRoundRect(faint, cornerRadius = CornerRadius(r, r))
                    val x0 = size.width * ((d.min - lo) / (hi - lo)).toFloat()
                    val x1 = size.width * ((d.max - lo) / (hi - lo)).toFloat()
                    drawRoundRect(
                        Brush.horizontalGradient(listOf(Color(0xFF9FD3FF), Color(0xFFFFD27A), Color(0xFFFF9A6B)), startX = 0f, endX = size.width),
                        topLeft = Offset(x0, 0f), size = Size((x1 - x0).coerceAtLeast(size.height), size.height), cornerRadius = CornerRadius(r, r)
                    )
                }
                Text("${d.max.roundToInt()}°", fontSize = Ts.meta, fontWeight = FontWeight.SemiBold, color = white, modifier = Modifier.padding(start = 8.dp).width(32.dp))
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

/** A sky to match: warm blue for clear days, slate for cloud, deep blue for rain, indigo at night. */
private fun skyBrush(sky: Sky, day: Boolean): Brush {
    val colors = when {
        !day -> listOf(Color(0xFF1B2347), Color(0xFF2E3A6E), Color(0xFF4A4F8C))
        sky == Sky.CLEAR -> listOf(Color(0xFF2F80ED), Color(0xFF56A8F5), Color(0xFFF2B65A))
        sky == Sky.PARTLY -> listOf(Color(0xFF3F7CC8), Color(0xFF6FA3D8), Color(0xFFB9C9D8))
        sky == Sky.STORM -> listOf(Color(0xFF2B2D42), Color(0xFF474A6B), Color(0xFF6B5B95))
        sky == Sky.RAIN || sky == Sky.HEAVY_RAIN || sky == Sky.DRIZZLE -> listOf(Color(0xFF26456E), Color(0xFF3D6A99), Color(0xFF6C8FB3))
        else -> listOf(Color(0xFF55657A), Color(0xFF7D8DA1), Color(0xFFA9B5C3))
    }
    return Brush.linearGradient(colors)
}

private fun aqiColor(aqi: Int) = when {
    aqi <= 50 -> Color(0xFF34C759)
    aqi <= 100 -> Color(0xFFB8E04A)
    aqi <= 200 -> Color(0xFFFFCC00)
    aqi <= 300 -> Color(0xFFFF9500)
    aqi <= 400 -> Color(0xFFFF3B30)
    else -> Color(0xFF8E1B1B)
}
