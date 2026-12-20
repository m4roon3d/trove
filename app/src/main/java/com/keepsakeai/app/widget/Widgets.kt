package com.keepsakeai.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.data.preferences.TodoStore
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

/** What the widget shows, read on each refresh. */
private data class Snapshot(
    val weather: Weather?,
    val cards: List<GlanceBrain.Card>,
    val spentToday: Double,
    val spentMonth: Double,
    val currency: String,
)

/** Reads everything the widget needs and asks the brain what matters now; schedules the next redraw. */
private suspend fun loadSnapshot(context: Context): Snapshot {
    val app = context.applicationContext as MindSpaceApp
    val weather = WeatherRepo.cached(app)
    return runCatching {
        val input = GlanceSources.input(app, weather)
        runCatching { GlanceRefresh.at(app, GlanceBrain.nextChange(input)) }
        Snapshot(weather, GlanceBrain.cards(input), input.spentToday, input.spentMonth, input.currency)
    }.getOrDefault(Snapshot(weather, emptyList(), 0.0, 0.0, "INR"))
}

/**
 * The one trove widget, a take on Pixel's At a Glance: weather where you are, then whatever matters most right now
 * (a meeting about to start, a storm, an order on its way, a bill due), on your theme's colours.
 */
class TroveWidget : GlanceAppWidget() {
    override val stateDefinition = androidx.glance.state.PreferencesGlanceStateDefinition

    override val sizeMode = SizeMode.Responsive(setOf(DpSize(130.dp, 120.dp), DpSize(260.dp, 120.dp), DpSize(260.dp, 220.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        ThemeStore.load(context)
        val wid = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(-1)
        val palette = ThemeStore.palette
        val first = loadSnapshot(context)
        val firstVersion = runCatching {
            androidx.glance.appwidget.state.getAppWidgetState(context, androidx.glance.state.PreferencesGlanceStateDefinition, id)[DATA_VERSION]
        }.getOrNull() ?: 0L
        provideContent {
            // The look is read while drawing, keyed to a version bumped on each save, so changes show at once.
            val version = androidx.glance.currentState(STYLE_VERSION) ?: 0L
            val style = androidx.compose.runtime.remember(version) { WidgetStyleStore.get(context, wid) }
            // Fresh data on every refresh, even while the widget is already being drawn.
            val dataVersion = androidx.glance.currentState(DATA_VERSION) ?: 0L
            val snap by androidx.compose.runtime.produceState(first, dataVersion) {
                if (dataVersion != firstVersion) value = loadSnapshot(context)
            }
            val hidden = androidx.glance.currentState(HIDDEN) ?: emptySet()
            val cycleAt = androidx.glance.currentState(CYCLE_AT) ?: 0L
            val cycle = if (System.currentTimeMillis() - cycleAt < 10 * 60_000L) androidx.glance.currentState(CYCLE) ?: 0 else 0
            TroveContent(context, wid, style, palette, snap, hidden, cycle)
        }
    }
}

/** Kept under its original name so a widget already on the home screen becomes this one. */
class MindSpaceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TroveWidget()
}

val STYLE_VERSION = androidx.datastore.preferences.core.longPreferencesKey("style_version")
val DATA_VERSION = androidx.datastore.preferences.core.longPreferencesKey("data_version")
val HIDDEN = androidx.datastore.preferences.core.stringSetPreferencesKey("hidden_cards")
val CYCLE = androidx.datastore.preferences.core.intPreferencesKey("cycle")
val CYCLE_AT = androidx.datastore.preferences.core.longPreferencesKey("cycle_at")

/** Redraws one placed widget with its saved look right away. */
suspend fun applyWidgetStyle(context: Context, appWidgetId: Int) {
    val id = runCatching { GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
    androidx.glance.appwidget.state.updateAppWidgetState(context, androidx.glance.state.PreferencesGlanceStateDefinition, id) {
        it.toMutablePreferences().apply { this[STYLE_VERSION] = System.currentTimeMillis() }
    }
    TroveWidget().update(context, id)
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

/** The chosen background (theme gradient, theme solid, theme light, dark or light glass) at the chosen opacity and corners. */
private fun backdrop(p: Palette, style: WidgetStyle, wDp: Float, hDp: Float): Bitmap {
    val scale = 2f
    val w = (wDp * scale).toInt().coerceIn(80, 1100)
    val h = (hDp * scale).toInt().coerceIn(80, 900)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val alpha = (style.opacity.coerceIn(0, 100) * 255 / 100)
    if (alpha == 0) return bmp
    val colors = style.backgroundColors(p).let { if (it.size == 1) it + it else it }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors.map { it.toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP)
        this.alpha = alpha
    }
    val r = style.radiusDp * scale
    Canvas(bmp).drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, paint)
    return bmp
}

@Composable
private fun TroveContent(context: Context, wid: Int, style: WidgetStyle, p: Palette, s: Snapshot, hidden: Set<String>, cycle: Int) {
    val size = LocalSize.current
    val wide = size.width >= 250.dp
    val tall = size.height >= 210.dp
    val light = style.useLightText
    val text = if (light) Color.White else p.inkLight
    val soft = if (light) Color.White.copy(alpha = 0.82f) else p.mutedLight
    val chip = if (light) Color.White.copy(alpha = 0.16f) else p.inkLight.copy(alpha = 0.07f)
    fun ts(color: Color, sp: Int, weight: FontWeight = FontWeight.Normal) =
        com.keepsakeai.app.widget.ts(color, (sp * style.scale).roundToInt(), weight)
    val settings = androidx.glance.appwidget.action.actionStartActivity(
        android.content.Intent(context, WidgetConfigActivity::class.java)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, wid)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
    )
    val w = s.weather
    val bg = backdrop(p, style, size.width.value, size.height.value)

    Box(
        GlanceModifier.fillMaxSize().cornerRadius(style.radiusDp.dp).background(ImageProvider(bg), ContentScale.FillBounds)
            .clickable(openApp("home"))
    ) {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
            // Weather.
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!style.shows(WidgetStyle.SHOW_WEATHER)) {
                    Column(GlanceModifier.defaultWeight()) {
                        Text(SimpleDateFormat("EEEE, d MMM", Locale.ENGLISH).format(java.util.Date()).lowercase(), style = ts(text, 16, FontWeight.Bold))
                    }
                } else if (w != null) {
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
                // The widget's own settings: background, transparency, text, corners, what to show.
                Box(
                    GlanceModifier.size(30.dp).cornerRadius(15.dp).background(ColorProvider(chip)).clickable(settings),
                    contentAlignment = Alignment.Center
                ) { Text("⚙", style = ts(text, 14, FontWeight.Bold)) }
            }

            Spacer(GlanceModifier.height(if (tall) 12.dp else 8.dp))

            // At a glance: what matters most right now.
            if (style.shows(WidgetStyle.SHOW_NEXT)) {
                val cards = s.cards.filter { it.key !in hidden }
                val room = if (tall) 3 else 1
                if (cards.isEmpty()) {
                    Text("All clear", style = ts(text, 14, FontWeight.Bold))
                    Text("Nothing needs you right now.", style = ts(soft, 11), maxLines = 1)
                } else {
                    val start = cycle.mod(cards.size)
                    val shown = (cards.drop(start) + cards.take(start)).take(room)
                    shown.forEachIndexed { n, c ->
                        if (n > 0) Spacer(GlanceModifier.height(6.dp))
                        CardRow(context, c, primary = n == 0, wide = wide, tall = tall, text = text, soft = soft, chip = chip, ts = ::ts)
                    }
                    if (cards.size > room) {
                        Spacer(GlanceModifier.height(4.dp))
                        Row(GlanceModifier.fillMaxWidth()) {
                            Spacer(GlanceModifier.defaultWeight())
                            Box(
                                GlanceModifier.cornerRadius(10.dp).background(ColorProvider(chip)).clickable(actionRunCallback<CycleCards>())
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("${start + 1}/${cards.size}  ›", style = ts(soft, 10, FontWeight.Medium)) }
                        }
                    }
                }
            }

            Spacer(GlanceModifier.defaultWeight())

            // Today's spend.
            if (style.shows(WidgetStyle.SHOW_SPEND)) Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(money(s.currency, s.spentToday), style = ts(text, 14, FontWeight.Bold))
                Text(" today", style = ts(soft, 11))
                if (wide) {
                    Spacer(GlanceModifier.defaultWeight())
                    Text("${money(s.currency, s.spentMonth)} this month", style = ts(soft, 11))
                }
            }

            // Five days and quick capture, when there's room.
            if (style.shows(WidgetStyle.SHOW_DAYS) && tall && wide && w != null && w.days.size > 1) {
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
            if (style.shows(WidgetStyle.SHOW_CAPTURE) && tall) {
                Spacer(GlanceModifier.height(10.dp))
                Row(GlanceModifier.fillMaxWidth().height(40.dp)) {
                    Capture(chip, text, R.drawable.ic_glyph_note, "note", "note")
                    Spacer(GlanceModifier.width(6.dp))
                    Capture(chip, text, R.drawable.ic_glyph_mic, "voice note", "journal",
                        androidx.glance.appwidget.action.actionStartActivity<com.keepsakeai.app.voice.VoiceNoteActivity>())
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
private fun RowScope.Capture(bg: Color, fg: Color, icon: Int, label: String, tab: String, action: androidx.glance.action.Action = openApp(tab)) {
    Box(
        GlanceModifier.defaultWeight().fillMaxHeight().cornerRadius(14.dp).background(ColorProvider(bg)).clickable(action),
        contentAlignment = Alignment.Center
    ) { Image(ImageProvider(icon), label, GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(ColorProvider(fg))) }
}

/** One card: icon, what it is, a line of detail, its button, and "not now" on the top one. */
@Composable
private fun CardRow(
    context: Context, c: GlanceBrain.Card, primary: Boolean, wide: Boolean, tall: Boolean,
    text: Color, soft: Color, chip: Color, ts: (Color, Int, FontWeight) -> androidx.glance.text.TextStyle,
) {
    Row(GlanceModifier.fillMaxWidth().clickable(glanceAction(context, c.open ?: GlanceBrain.Act.Tab("home"), c)), verticalAlignment = Alignment.CenterVertically) {
        Text(c.icon, style = ts(text, if (primary) 18 else 14, FontWeight.Normal))
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(c.title, style = ts(text, if (primary) 14 else 12, if (primary) FontWeight.Bold else FontWeight.Medium), maxLines = if (primary && tall) 2 else 1)
            if (c.sub != null && (primary || wide)) Text(c.sub, style = ts(soft, 11, FontWeight.Normal), maxLines = 1)
        }
        if (wide && c.act != null) {
            Spacer(GlanceModifier.width(6.dp))
            Box(
                GlanceModifier.cornerRadius(12.dp).background(ColorProvider(chip)).clickable(glanceAction(context, c.act, c))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) { Text(c.act.label, style = ts(text, 11, FontWeight.Bold)) }
        }
        if (primary && wide && c.kind != GlanceBrain.Kind.ALERT) {
            Spacer(GlanceModifier.width(4.dp))
            Box(
                GlanceModifier.size(24.dp).cornerRadius(12.dp).clickable(
                    c.reminderId?.let { rid -> actionRunCallback<ForgetReminder>(androidx.glance.action.actionParametersOf(IdParam to rid, CardKeyParam to c.key)) }
                        ?: actionRunCallback<NotNow>(androidx.glance.action.actionParametersOf(CardKeyParam to c.key, KindParam to c.kind.name))
                ),
                contentAlignment = Alignment.Center
            ) { Text("✕", style = ts(soft, 11, FontWeight.Medium)) }
        }
    }
}

private fun newTask(i: android.content.Intent) = i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

private fun glanceAction(context: Context, a: GlanceBrain.Act, c: GlanceBrain.Card): androidx.glance.action.Action = when (a) {
    is GlanceBrain.Act.Link -> androidx.glance.appwidget.action.actionStartActivity(newTask(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(a.url))))
    is GlanceBrain.Act.Directions -> androidx.glance.appwidget.action.actionStartActivity(
        newTask(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(com.keepsakeai.app.maps.Directions.url(a.place))))
    )
    is GlanceBrain.Act.Event -> androidx.glance.appwidget.action.actionStartActivity(newTask(CalendarReader.openIntent(a.id)))
    is GlanceBrain.Act.Tick -> actionRunCallback<TickTodo>(androidx.glance.action.actionParametersOf(IdParam to a.todoId, CardKeyParam to c.key))
    is GlanceBrain.Act.Dismiss -> actionRunCallback<DismissReminder>(androidx.glance.action.actionParametersOf(IdParam to a.reminderId, CardKeyParam to c.key))
    is GlanceBrain.Act.App -> context.packageManager.getLaunchIntentForPackage(a.pkg)?.let { androidx.glance.appwidget.action.actionStartActivity(newTask(it)) } ?: openApp("home")
    is GlanceBrain.Act.Tab -> openApp(a.tab)
    is GlanceBrain.Act.Memory -> androidx.glance.appwidget.action.actionStartActivity(
        android.content.Intent(context, com.keepsakeai.app.MainActivity::class.java)
            .putExtra(com.keepsakeai.app.MainActivity.EXTRA_OPEN_MEMORY, a.id)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
    )
}

val IdParam = ActionParameters.Key<Long>("id")
val CardKeyParam = ActionParameters.Key<String>("card")
val KindParam = ActionParameters.Key<String>("kind")

/** Hides a card on this widget straight away; the next refresh leaves it out for good. */
private suspend fun hideCard(context: Context, id: GlanceId, key: String?) {
    if (key == null) return
    androidx.glance.appwidget.state.updateAppWidgetState(context, androidx.glance.state.PreferencesGlanceStateDefinition, id) {
        it.toMutablePreferences().apply { this[HIDDEN] = (this[HIDDEN] ?: emptySet()) + key }
    }
    TroveWidget().update(context, id)
}

/** "done" on a to-do card: ticks it off and quiets its reminder. */
class TickTodo : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[IdParam] ?: return
        val todos = TodoStore(context)
        if (todos.all().firstOrNull { it.id == id }?.done == false) todos.toggle(id)
        runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(context, id) }
        ReminderStore(context).let { r -> if (r.all().any { it.id == id }) r.update(id) { it.copy(status = "dismissed", notifyAt = 0L) } }
        hideCard(context, glanceId, parameters[CardKeyParam])
    }
}

/** "paid" or "done" on a reminder card: dismisses it, and ticks off a matching to-do. */
class DismissReminder : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[IdParam] ?: return
        val store = ReminderStore(context)
        val r = store.all().firstOrNull { it.id == id }
        runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(context, id) }
        store.update(id) { it.copy(status = "dismissed", notifyAt = 0L) }
        if (r != null) {
            val todos = TodoStore(context)
            todos.all().filter { !it.done && (it.id == id || GlanceSources.sameThing(it.text, r.title)) }.forEach { todos.toggle(it.id) }
        }
        hideCard(context, glanceId, parameters[CardKeyParam])
    }
}

/** "✕" on a reminder's card: dismisses that reminder for good (to-dos are left as they are). */
class ForgetReminder : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[IdParam] ?: return
        runCatching { com.keepsakeai.app.worker.ReminderWorker.stop(context, id) }
        ReminderStore(context).update(id) { it.copy(status = "dismissed", notifyAt = 0L) }
        hideCard(context, glanceId, parameters[CardKeyParam])
    }
}

/** "✕" on the top card: hides it for a few hours, and shows that kind of card a little lower for a while. */
class NotNow : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val key = parameters[CardKeyParam] ?: return
        val kind = runCatching { GlanceBrain.Kind.valueOf(parameters[KindParam] ?: "") }.getOrNull() ?: GlanceBrain.Kind.MOMENT
        GlanceMemory.notNow(context, key, kind)
        hideCard(context, glanceId, key)
    }
}

/** "1/4 ›": shows the next card. */
class CycleCards : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        androidx.glance.appwidget.state.updateAppWidgetState(context, androidx.glance.state.PreferencesGlanceStateDefinition, glanceId) {
            it.toMutablePreferences().apply {
                val fresh = System.currentTimeMillis() - (this[CYCLE_AT] ?: 0L) < 10 * 60_000L
                this[CYCLE] = (if (fresh) this[CYCLE] ?: 0 else 0) + 1
                this[CYCLE_AT] = System.currentTimeMillis()
            }
        }
        TroveWidget().update(context, glanceId)
    }
}
