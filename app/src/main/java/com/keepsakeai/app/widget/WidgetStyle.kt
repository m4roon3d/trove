package com.keepsakeai.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.keepsakeai.app.ui.theme.Palette

/**
 * How one placed widget looks. Background: the theme's gradient, the theme's solid colour, dark glass or light glass,
 * at any transparency. Text: light, dark, or picked to suit the background. Plus text size, corner roundness and
 * which parts to show.
 */
data class WidgetStyle(
    val opacity: Int = 70,
    val tint: String = TINT_THEME,
    val lightText: Boolean = true,
    val text: String = TEXT_AUTO,
    val textSize: Int = 1,
    val corners: Int = 1,
    val show: Int = SHOW_ALL,
) {
    /** Light text unless the background is light (or dark text was chosen). */
    val useLightText: Boolean get() = when (text) {
        TEXT_LIGHT -> true
        TEXT_DARK -> false
        else -> tint != TINT_WHITE && tint != TINT_THEME_LIGHT
    }
    val scale: Float get() = listOf(0.88f, 1f, 1.15f)[textSize.coerceIn(0, 2)]
    val radiusDp: Int get() = listOf(8, 22, 34)[corners.coerceIn(0, 2)]
    fun shows(part: Int) = show and part != 0

    companion object {
        const val TINT_THEME = "theme"
        const val TINT_THEME_SOLID = "solid"
        const val TINT_THEME_LIGHT = "themelight"
        const val TINT_BLACK = "black"
        const val TINT_WHITE = "white"
        const val TEXT_AUTO = "auto"
        const val TEXT_LIGHT = "light"
        const val TEXT_DARK = "dark"
        const val SHOW_WEATHER = 1
        const val SHOW_NEXT = 2
        const val SHOW_SPEND = 4
        const val SHOW_DAYS = 8
        const val SHOW_CAPTURE = 16
        const val SHOW_ALL = 31
    }
}

/** Per-widget styles, keyed by the launcher's widget id. */
object WidgetStyleStore {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("widget_styles", Context.MODE_PRIVATE)
    private val keys = listOf("opacity", "tint", "light", "text", "size", "corners", "show")

    fun get(c: Context, id: Int): WidgetStyle = prefs(c).let { p ->
        // Saved before the text setting existed: dark text meant the theme's light background.
        if (!p.contains("$id.text") && p.contains("$id.light") && !p.getBoolean("$id.light", true)) {
            return@let WidgetStyle(opacity = p.getInt("$id.opacity", 70), tint = WidgetStyle.TINT_THEME_LIGHT, lightText = false, text = WidgetStyle.TEXT_DARK)
        }
        WidgetStyle(
            opacity = p.getInt("$id.opacity", 70),
            tint = p.getString("$id.tint", WidgetStyle.TINT_THEME) ?: WidgetStyle.TINT_THEME,
            lightText = p.getBoolean("$id.light", true),
            text = p.getString("$id.text", WidgetStyle.TEXT_AUTO) ?: WidgetStyle.TEXT_AUTO,
            textSize = p.getInt("$id.size", 1),
            corners = p.getInt("$id.corners", 1),
            show = p.getInt("$id.show", WidgetStyle.SHOW_ALL),
        )
    }

    fun save(c: Context, id: Int, s: WidgetStyle) {
        prefs(c).edit().putInt("$id.opacity", s.opacity.coerceIn(0, 100)).putString("$id.tint", s.tint).putBoolean("$id.light", s.lightText)
            .putString("$id.text", s.text).putInt("$id.size", s.textSize).putInt("$id.corners", s.corners).putInt("$id.show", s.show)
            // Bumped on every save so a widget already on screen redraws with the new look.
            .putLong("$id.version", System.currentTimeMillis()).apply()
    }

    fun version(c: Context, id: Int) = prefs(c).getLong("$id.version", 0L)

    fun remove(c: Context, ids: IntArray) {
        val e = prefs(c).edit()
        ids.forEach { id -> (keys + "version").forEach { k -> e.remove("$id.$k") } }
        e.apply()
    }
}

/** The background colours for a style: a gradient (one colour for solid backgrounds). */
fun WidgetStyle.backgroundColors(p: Palette): List<Color> = when (tint) {
    WidgetStyle.TINT_THEME_SOLID -> listOf(p.primary)
    WidgetStyle.TINT_THEME_LIGHT -> listOf(p.lightBase, p.tertiaryLight, p.lightBaseBottom)
    WidgetStyle.TINT_BLACK -> listOf(Color(0xFF0B0F1A))
    WidgetStyle.TINT_WHITE -> listOf(Color(0xFFFFFFFF))
    else -> listOf(p.primaryDeep, p.primary, p.secondary)
}

/** The colours a widget draws with. */
data class WidgetColors(
    val bg: Color, val text: Color, val soft: Color, val chip: Color,
    val accent: Color, val good: Color, val warn: Color, val alert: Color,
)

fun WidgetStyle.colors(p: Palette): WidgetColors {
    val base = when (tint) {
        WidgetStyle.TINT_BLACK -> Color(0xFF0B0F1A)
        WidgetStyle.TINT_WHITE -> Color.White
        else -> if (useLightText) p.darkBase else p.lightBase
    }
    val bg = base.copy(alpha = opacity.coerceIn(0, 100) / 100f)
    return if (useLightText) WidgetColors(
        bg, Color.White, Color(0xD9FFFFFF), Color.White.copy(alpha = 0.16f),
        p.secondaryBright, Color(0xFF34D399), Color(0xFFFBBF24), Color(0xFFFB7185),
    ) else WidgetColors(
        bg, Color(0xFF0F172A), Color(0xFF475569), Color(0xFF0F172A).copy(alpha = 0.08f),
        p.primaryDeep, Color(0xFF059669), Color(0xFFB45309), Color(0xFFE11D48),
    )
}
