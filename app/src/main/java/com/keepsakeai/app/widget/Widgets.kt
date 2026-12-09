package com.keepsakeai.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.R
import com.keepsakeai.app.calendar.CalendarReader
import com.keepsakeai.app.data.preferences.EntityStore
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.data.preferences.TodoStore
import com.keepsakeai.app.ui.brief.buildBrief
import com.keepsakeai.app.ui.spend.DAY
import com.keepsakeai.app.ui.spend.startOfDay
import com.keepsakeai.app.ui.theme.Palette
import com.keepsakeai.app.ui.theme.ThemeStore
import com.keepsakeai.app.weather.Weather
import com.keepsakeai.app.weather.WeatherMath
import com.keepsakeai.app.weather.WeatherRepo
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/** What the widget shows, read once per update. */
private data class Snapshot(
    val weather: Weather?,
    val next: String?,
    val nextSub: String?,
    val more: List<String>,
    val spentToday: Double,
    val spentMonth: Double,
    val currency: String,
)

/**
 * The one trove widget: weather where you are, what's next, and today's spend, on your theme's colours.
 * How see-through it is: set when it's placed (or by long-press → reconfigure), or by tapping ◐ on the widget.
 */
class TroveWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(130.dp, 120.dp), DpSize(260.dp, 120.dp), DpSize(260.dp, 220.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        ThemeStore.load(context)
        val wid = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(-1)
        val style = WidgetStyleStore.get(context, wid)
        val palette = ThemeStore.palette
        val app = context.applicationContext as MindSpaceApp
        val now = System.currentTimeMillis()
        val start = startOfDay(now)
        val snap = runCatching {
            val events = runCatching { CalendarReader.events(app, start, start + DAY) }.getOrDefault(emptyList())
            val lines = buildBrief(
                ReminderStore(app).all(), TodoStore(app).all(), app.database.dao().getRecentMemories(200),
                emptyList(), 0, emptyMap(), emptySet(), now, events = events, entities = EntityStore(app).all()
            ).today
            val all = app.database.dao().observeAllExpenses().first().filter { it.type == com.keepsakeai.app.data.local.TxnType.EXPENSE }
            val monthStart = startOfDay(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis)
            Snapshot(
                weather = WeatherRepo.cached(app),
                next = lines.firstOrNull()?.text, nextSub = lines.firstOrNull()?.sub,
                more = lines.drop(1).take(2).map { it.text },
                spentToday = all.filter { it.timestamp >= start }.sumOf { it.amount },
                spentMonth = all.filter { it.timestamp >= monthStart }.sumOf { it.amount },
                currency = app.apiKeyStore.defaultCurrency.ifBlank { "INR" },
            )
        }.getOrDefault(Snapshot(WeatherRepo.cached(app), null, null, emptyList(), 0.0, 0.0, "INR"))
        provideContent { TroveContent(context, style, palette, snap) }
    }
}

/** Kept under its original name so a widget already on the home screen becomes this one. */
class MindSpaceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TroveWidget()
}

/** ◐ on the widget: steps through solid → see-through → clear. */
class CycleOpacity : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val wid = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(glanceId) }.getOrDefault(-1)
        val s = WidgetStyleStore.get(context, wid)
        WidgetStyleStore.save(context, wid, s.copy(opacity = WidgetLook.nextOpacity(s.opacity)))
        TroveWidget().updateAll(context)
    }
}

/** Plain rules for the widget, unit-tested. */
object WidgetLook {
    val steps = listOf(100, 80, 60, 40, 20, 0)

    fun nextOpacity(current: Int): Int = steps.firstOrNull { it < current } ?: steps.first()

    fun emoji(code: Int, day: Boolean): String = when (WeatherMath.sky(code)) {
        WeatherMath.Sky.CLEAR -> if (day) "☀️" else "🌙"
        WeatherMath.Sky.PARTLY -> if (day) "⛅" else "☁️"
        WeatherMath.Sky.CLOUDY -> "☁️"
        WeatherMath.Sky.FOG -> "🌫️"
        WeatherMath.Sky.DRIZZLE -> "🌦️"
        WeatherMath.Sky.RAIN, WeatherMath.Sky.HEAVY_RAIN -> "🌧️"
        WeatherMath.Sky.STORM -> "⛈️"
        WeatherMath.Sky.SNOW -> "❄️"
    }
}

/** The theme's gradient (or a soft light one for dark text), at the chosen opacity, with rounded corners. */
private fun backdrop(p: Palette, style: WidgetStyle, wDp: Float, hDp: Float): Bitmap {
    val scale = 2f
    val w = (wDp * scale).toInt().coerceIn(80, 1100)
    val h = (hDp * scale).toInt().coerceIn(80, 900)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val alpha = (style.opacity.coerceIn(0, 100) * 255 / 100)
    if (alpha == 0) return bmp
    val colors = if (style.lightText) listOf(p.primaryDeep, p.primary, p.secondary) else listOf(p.lightBase, p.tertiaryLight, p.lightBaseBottom)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors.map { it.toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP)
        this.alpha = alpha
    }
    val r = 26f * scale
    Canvas(bmp).drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, paint)
    return bmp
}

@Composable
private fun TroveContent(context: Context, style: WidgetStyle, p: Palette, s: Snapshot) {
    val size = LocalSize.current
    val wide = size.width >= 250.dp
    val tall = size.height >= 210.dp
    val text = if (style.lightText) Color.White else p.inkLight
    val soft = if (style.lightText) Color.White.copy(alpha = 0.82f) else p.mutedLight
    val chip = if (style.lightText) Color.White.copy(alpha = 0.16f) else p.inkLight.copy(alpha = 0.07f)
    val w = s.weather
    val bg = backdrop(p, style, size.width.value, size.height.value)

    Box(
        GlanceModifier.fillMaxSize().cornerRadius(26.dp).background(ImageProvider(bg), ContentScale.FillBounds)
            .clickable(openApp("home"))
    ) {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            // Weather.
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (w != null) {
                    Text(WidgetLook.emoji(w.now.code, w.now.isDay), style = ts(text, if (wide) 30 else 24))
                    Spacer(GlanceModifier.width(8.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("${w.now.temp.roundToInt()}°", style = ts(text, if (wide) 28 else 24, FontWeight.Bold))
                            if (wide) {
                                Spacer(GlanceModifier.width(6.dp))
                                Text(WeatherMath.label(w.now.code), style = ts(text, 13, FontWeight.Medium), maxLines = 1)
                            }
                        }
                        val today = w.days.firstOrNull()
                        Text(
                            listOfNotNull(today?.let { "${it.max.roundToInt()}° / ${it.min.roundToInt()}°" }, w.place?.substringBefore(",")).joinToString(" · "),
                            style = ts(soft, 11), maxLines = 1
                        )
                    }
                } else {
                    Column(GlanceModifier.defaultWeight()) {
                        Text(SimpleDateFormat("EEEE", Locale.ENGLISH).format(java.util.Date()).lowercase(), style = ts(text, 18, FontWeight.Bold))
                        Text("open trove for the weather", style = ts(soft, 11))
                    }
                }
                // Transparency, right on the widget.
                Box(
                    GlanceModifier.size(30.dp).cornerRadius(15.dp).background(ColorProvider(chip)).clickable(actionRunCallback<CycleOpacity>()),
                    contentAlignment = Alignment.Center
                ) { Text("◐", style = ts(text, 14, FontWeight.Bold)) }
            }

            Spacer(GlanceModifier.height(if (tall) 12.dp else 8.dp))

            // Next up.
            Text("next up", style = ts(soft, 10, FontWeight.Medium))
            Text(s.next ?: "Nothing planned. A clear day.", style = ts(text, 14, FontWeight.Bold), maxLines = if (tall) 2 else 1)
            if (wide && s.nextSub != null) Text(s.nextSub, style = ts(soft, 11), maxLines = 1)
            if (tall) s.more.forEach { m -> Text("· $m", style = ts(soft, 12), maxLines = 1) }

            Spacer(GlanceModifier.defaultWeight())

            // Today's spend.
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(money(s.currency, s.spentToday), style = ts(text, 14, FontWeight.Bold))
                Text(" today", style = ts(soft, 11))
                if (wide) {
                    Spacer(GlanceModifier.defaultWeight())
                    Text("${money(s.currency, s.spentMonth)} this month", style = ts(soft, 11))
                }
            }

            // Five days and quick capture, when there's room.
            if (tall && wide && w != null && w.days.size > 1) {
                Spacer(GlanceModifier.height(10.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    w.days.drop(1).take(5).forEach { d ->
                        Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH).lowercase(), style = ts(soft, 10))
                            Text(WidgetLook.emoji(d.code, true), style = ts(text, 14))
                            Text("${d.max.roundToInt()}°", style = ts(text, 11, FontWeight.Medium))
                        }
                    }
                }
            }
            if (tall) {
                Spacer(GlanceModifier.height(10.dp))
                Row(GlanceModifier.fillMaxWidth().height(40.dp)) {
                    Capture(chip, text, R.drawable.ic_glyph_note, "note", "note")
                    Spacer(GlanceModifier.width(6.dp))
                    Capture(chip, text, R.drawable.ic_glyph_mic, "voice", "journal")
                    Spacer(GlanceModifier.width(6.dp))
                    Capture(chip, text, R.drawable.ic_glyph_camera, "photo", "camera")
                    Spacer(GlanceModifier.width(6.dp))
                    Capture(chip, text, R.drawable.ic_glyph_spark, "ask", "pilot")
                }
            }
        }
    }
}

@Composable
private fun RowScope.Capture(bg: Color, fg: Color, icon: Int, label: String, tab: String) {
    Box(
        GlanceModifier.defaultWeight().fillMaxHeight().cornerRadius(14.dp).background(ColorProvider(bg)).clickable(openApp(tab)),
        contentAlignment = Alignment.Center
    ) { Image(ImageProvider(icon), label, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(ColorProvider(fg))) }
}
