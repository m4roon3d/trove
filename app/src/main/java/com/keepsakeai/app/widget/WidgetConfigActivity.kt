package com.keepsakeai.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.keepsakeai.app.ui.components.GlassButton
import com.keepsakeai.app.ui.components.GradientButton
import com.keepsakeai.app.ui.theme.Display
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.MindSpaceTheme
import com.keepsakeai.app.ui.theme.ThemeStore
import com.keepsakeai.app.ui.theme.Ts
import kotlinx.coroutines.launch

/** Opens when a trove widget is added (or long-pressed and reconfigured): pick how see-through it is and its colours. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        ThemeStore.load(this)
        val initial = WidgetStyleStore.get(this, id)
        setContent {
            MindSpaceTheme {
                val scope = rememberCoroutineScope()
                ConfigScreen(
                    initial,
                    onSave = { s ->
                        WidgetStyleStore.save(this, id, s)
                        scope.launch {
                            runCatching { applyWidgetStyle(applicationContext, id) }
                            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                            finish()
                        }
                    },
                    onCancel = { finish() }
                )
            }
        }
    }
}

@Composable
private fun ConfigScreen(initial: WidgetStyle, onSave: (WidgetStyle) -> Unit, onCancel: () -> Unit) {
    val c = LocalFlow.current
    var opacity by remember { mutableFloatStateOf(initial.opacity.toFloat()) }
    var tint by remember { mutableStateOf(initial.tint) }
    var textMode by remember { mutableStateOf(initial.text) }
    var textSize by remember { mutableStateOf(initial.textSize) }
    var corners by remember { mutableStateOf(initial.corners) }
    var show by remember { mutableStateOf(initial.show) }
    val style = WidgetStyle(opacity.toInt(), tint, textMode != WidgetStyle.TEXT_DARK, textMode, textSize, corners, show)

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.base, c.baseBottom))).systemBarsPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(Gap.l),
            verticalArrangement = Arrangement.spacedBy(Gap.l)
        ) {
            Column {
                Text("widget settings", fontSize = Ts.meta, color = c.muted, fontWeight = FontWeight.SemiBold)
                Text("trove widget", style = MaterialTheme.typography.headlineMedium, color = c.text)
            }

            // Live preview over a stand-in wallpaper, so transparency actually shows something behind it.
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF6D28D9), Color(0xFFDB2777), Color(0xFFF59E0B), Color(0xFF0EA5E9))))
                    .padding(Gap.xl),
                contentAlignment = Alignment.Center
            ) { Preview(style) }

            Section("background") {
                Choice(
                    listOf(
                        WidgetStyle.TINT_THEME to "theme gradient", WidgetStyle.TINT_THEME_SOLID to "theme colour",
                        WidgetStyle.TINT_THEME_LIGHT to "theme light", WidgetStyle.TINT_BLACK to "dark glass", WidgetStyle.TINT_WHITE to "light glass",
                    ), tint
                ) { tint = it }
            }

            Section("transparency", trailing = when { opacity < 3 -> "fully clear"; opacity > 97 -> "solid"; else -> "${100 - opacity.toInt()}% see-through" }) {
                Slider(
                    value = opacity, onValueChange = { opacity = it }, valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = Flow.Indigo, activeTrackColor = Flow.Indigo, inactiveTrackColor = c.divider)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Gap.s)) {
                    listOf(0, 25, 50, 75, 100).forEach { v ->
                        val on = opacity.toInt() == v
                        Box(
                            Modifier.clip(CircleShape).background(if (on) c.chipSelected else c.glass).border(1.dp, c.glassBorder, CircleShape)
                                .clickable { opacity = v.toFloat() }.padding(horizontal = Gap.m, vertical = Gap.xs)
                        ) { Text(if (v == 0) "clear" else if (v == 100) "solid" else "${100 - v}%", fontSize = Ts.meta, color = if (on) c.onChipSelected else c.text) }
                    }
                }
            }

            Section("text colour") {
                Choice(listOf(WidgetStyle.TEXT_AUTO to "to suit background", WidgetStyle.TEXT_LIGHT to "light", WidgetStyle.TEXT_DARK to "dark"), textMode) { textMode = it }
            }
            Section("text size") {
                Choice(listOf("0" to "small", "1" to "medium", "2" to "large"), textSize.toString()) { textSize = it.toInt() }
            }
            Section("corners") {
                Choice(listOf("0" to "square", "1" to "rounded", "2" to "round"), corners.toString()) { corners = it.toInt() }
            }
            Section("show") {
                listOf(
                    WidgetStyle.SHOW_WEATHER to "weather", WidgetStyle.SHOW_NEXT to "at a glance cards", WidgetStyle.SHOW_SPEND to "today's spend",
                    WidgetStyle.SHOW_DAYS to "next 5 days (tall widget)", WidgetStyle.SHOW_CAPTURE to "quick capture (tall widget)",
                ).forEach { (bit, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, fontSize = Ts.body, color = c.text, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(checked = show and bit != 0, onCheckedChange = { on -> show = if (on) show or bit else show and bit.inv() })
                    }
                }
            }
            Text("Tap ⚙ on the widget, or long-press it, to come back here.", fontSize = Ts.meta, color = c.muted)
        }
        Row(Modifier.padding(Gap.l), horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalAlignment = Alignment.CenterVertically) {
            GlassButton("cancel", onClick = onCancel)
            GradientButton("save", onClick = { onSave(style) }, modifier = Modifier.weight(1f))
        }
    }
}

/** Roughly what the widget will look like with [style]. */
@Composable
private fun Preview(style: WidgetStyle) {
    val pal = ThemeStore.palette
    val a = style.opacity / 100f
    val bg = style.backgroundColors(pal).map { it.copy(alpha = it.alpha * a) }
    val light = style.useLightText
    val ink = if (light) Color.White else pal.inkLight
    val inkSoft = if (light) Color.White.copy(alpha = 0.82f) else pal.mutedLight
    val k = style.scale
    val brush = if (bg.size == 1) androidx.compose.ui.graphics.SolidColor(bg.first()) else Brush.linearGradient(bg)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(style.radiusDp.dp)).background(brush).padding(Gap.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (style.shows(WidgetStyle.SHOW_WEATHER)) {
                Text("⛅", fontSize = Ts.lead * k)
                Spacer(Modifier.width(Gap.s))
                Column(Modifier.weight(1f)) {
                    Text("26°  Partly cloudy", color = ink, fontSize = Ts.title * k, fontWeight = FontWeight.Bold)
                    Text("29° / 18° · Jayanagar", color = inkSoft, fontSize = Ts.meta * k)
                }
            } else Text("wednesday, 9 dec", color = ink, fontSize = Ts.title * k, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("⚙", color = ink, fontSize = Ts.title * k)
        }
        if (style.shows(WidgetStyle.SHOW_NEXT)) {
            Spacer(Modifier.height(Gap.s))
            Text("📹  Team sync", color = ink, fontSize = Ts.body * k, fontWeight = FontWeight.SemiBold)
            Text("in 12 min · 11 am", color = inkSoft, fontSize = Ts.caption * k)
        }
        if (style.shows(WidgetStyle.SHOW_SPEND)) {
            Spacer(Modifier.height(Gap.s))
            Text("₹1,240 today", color = ink, fontSize = Ts.body * k, fontWeight = FontWeight.SemiBold)
        }
        if (style.shows(WidgetStyle.SHOW_DAYS)) {
            Spacer(Modifier.height(Gap.s))
            Text("thu ⛅ 28°   fri 🌦️ 26°   sat ☀️ 29°", color = inkSoft, fontSize = Ts.meta * k)
        }
        if (style.shows(WidgetStyle.SHOW_CAPTURE)) {
            Spacer(Modifier.height(Gap.s))
            Text("note · voice · photo · ask", color = inkSoft, fontSize = Ts.meta * k)
        }
    }
}

@Composable
private fun Section(title: String, trailing: String? = null, content: @Composable () -> Unit) {
    val c = LocalFlow.current
    Column(verticalArrangement = Arrangement.spacedBy(Gap.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = Ts.title, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f))
            if (trailing != null) Text(trailing, fontSize = Ts.meta, color = c.muted)
        }
        content()
    }
}

/** Chips that wrap onto more lines. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Choice(choices: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    val c = LocalFlow.current
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Gap.s), verticalArrangement = Arrangement.spacedBy(Gap.s)) {
        choices.forEach { (key, text) ->
            val on = key == selected
            Box(
                Modifier.clip(CircleShape).background(if (on) c.chipSelected else c.glass)
                    .border(1.dp, if (on) c.chipSelected else c.glassBorder, CircleShape)
                    .clickable { onPick(key) }.padding(horizontal = Gap.m, vertical = Gap.s)
            ) { Text(text, fontSize = Ts.body, fontWeight = FontWeight.SemiBold, color = if (on) c.onChipSelected else c.text) }
        }
    }
}

@Composable
private fun PreviewLine(dot: Color, title: String, sub: String, wc: WidgetColors) {
    Row(Modifier.padding(vertical = Gap.xs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(Gap.s))
        Column {
            Text(title, color = wc.text, fontSize = Ts.body, fontWeight = FontWeight.Medium)
            Text(sub, color = wc.soft, fontSize = Ts.meta)
        }
    }
}
