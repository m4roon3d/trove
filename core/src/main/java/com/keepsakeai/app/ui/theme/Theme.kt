package com.keepsakeai.app.ui.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ── Palettes ─────────────────────────────────────────────────────────

@Immutable
data class Palette(
    val id: String,
    val name: String,
    val tagline: String,
    val primary: Color,
    val primaryDeep: Color,
    val secondary: Color,
    val secondaryBright: Color,
    val tertiary: Color,
    val tertiaryLight: Color,
    val accent: Color,
    val titleEnd: Color,
    val lightBase: Color,
    val lightBaseBottom: Color,
    val darkBase: Color,
    val darkBaseBottom: Color,
    val glows: List<Color>, // three glow hues for the backdrop
    // Text and glass tones. Most palettes use cool slate; warm ones bring their own.
    val inkLight: Color = Color(0xFF0F172A),
    val softLight: Color = Color(0xFF334155),
    val mutedLight: Color = Color(0xFF64748B),
    val inkDark: Color = Color(0xFFF8FAFC),
    val softDark: Color = Color(0xFFCBD5E1),
    val mutedDark: Color = Color(0xFF94A3B8),
    val glassDark: Color = Color(0xA8171F34),
    /** Little steam wisps rise off the pilot button. */
    val steam: Boolean = false,
    /** Heading face; null keeps Plus Jakarta Sans. */
    val headingFont: androidx.compose.ui.text.font.FontFamily? = null,
    /** Something alive behind the feed. */
    val backdrop: Backdrop = Backdrop.NONE,
    /** Cards sit a little crooked with a strip of tape on top. */
    val scrapbook: Boolean = false,
    /** XP and levels for ticking things off, with a coin sound. */
    val arcade: Boolean = false,
    /** Quiet and flat: no glows or gradients, solid cards with a hairline edge, one accent colour. */
    val minimal: Boolean = false,
    val cardLight: Color = Color.White,
    val lineLight: Color = Color(0xFFE5E7EB),
    val cardDark: Color = Color(0xFF161616),
    val lineDark: Color = Color(0xFF2A2A2A),
)

enum class Backdrop { NONE, RAIN, STARS, BUNTING, PAPER }

object Palettes {
    val Lagoon = Palette(
        "lagoon", "Lagoon", "Teal, aqua & ocean blue",
        primary = Color(0xFF0D9488), primaryDeep = Color(0xFF0F766E),
        secondary = Color(0xFF06B6D4), secondaryBright = Color(0xFF67E8F9),
        tertiary = Color(0xFF3B82F6), tertiaryLight = Color(0xFF93C5FD),
        accent = Color(0xFF10B981), titleEnd = Color(0xFF22D3EE),
        lightBase = Color(0xFFF2FBFA), lightBaseBottom = Color(0xFFE6F5F4),
        darkBase = Color(0xFF061417), darkBaseBottom = Color(0xFF040E10),
        glows = listOf(Color(0xFF2DD4BF), Color(0xFF38BDF8), Color(0xFF3B82F6)),
    )
    /** Lagoon's calmer sibling: muted teal and slate with a touch of brass. */
    val Harbour = Palette(
        "harbour", "Harbour", "Deep teal, slate & brass",
        primary = Color(0xFF2F6F73), primaryDeep = Color(0xFF245A5E),
        secondary = Color(0xFF5B9AA0), secondaryBright = Color(0xFF9CC5C8),
        tertiary = Color(0xFF5F7A99), tertiaryLight = Color(0xFFA9B9CC),
        accent = Color(0xFFB8A27A), titleEnd = Color(0xFF7FB0B3),
        lightBase = Color(0xFFF4F7F7), lightBaseBottom = Color(0xFFE9EFEF),
        darkBase = Color(0xFF0A1315), darkBaseBottom = Color(0xFF070E10),
        glows = listOf(Color(0xFF3F7F83), Color(0xFF5F7A99), Color(0xFFB8A27A)),
    )
    /** Warm and cosy: cinnamon, saffron and cardamom on milky tea, with steam off the pilot button. */
    val Chai = Palette(
        "chai", "Masala Chai", "Cinnamon, saffron & cardamom",
        primary = Color(0xFFB5651D), primaryDeep = Color(0xFF8C4A14),
        secondary = Color(0xFFD9A441), secondaryBright = Color(0xFFF2D19B),
        tertiary = Color(0xFF7A8B4E), tertiaryLight = Color(0xFFB9C48F),
        accent = Color(0xFFC8553D), titleEnd = Color(0xFFD9A441),
        lightBase = Color(0xFFF8EFE4), lightBaseBottom = Color(0xFFF1E3D3),
        darkBase = Color(0xFF1A110B), darkBaseBottom = Color(0xFF120B07),
        glows = listOf(Color(0xFFD9A441), Color(0xFFB5651D), Color(0xFF7A8B4E)),
        inkLight = Color(0xFF3B2418), softLight = Color(0xFF5C3D2A), mutedLight = Color(0xFF8A6A55),
        inkDark = Color(0xFFFFF6EC), softDark = Color(0xFFE6D5C3), mutedDark = Color(0xFFB39A86),
        glassDark = Color(0xA82A1C14),
        steam = true,
    )
    /** Paper, tape and handwriting: memories as a keepsake album. */
    val Scrapbook = Palette(
        "scrapbook", "Scrapbook", "Paper, tape & ink",
        primary = Color(0xFF2F6FA3), primaryDeep = Color(0xFF1F4E79),
        secondary = Color(0xFFE0A526), secondaryBright = Color(0xFFF2C94C),
        tertiary = Color(0xFFC0573E), tertiaryLight = Color(0xFFE8A08F),
        accent = Color(0xFFD9534F), titleEnd = Color(0xFF2F6FA3),
        lightBase = Color(0xFFFBF7EE), lightBaseBottom = Color(0xFFF3ECDD),
        darkBase = Color(0xFF1E1B16), darkBaseBottom = Color(0xFF16130F),
        glows = listOf(Color(0xFFF2C94C), Color(0xFFE8A08F), Color(0xFF9CC3E0)),
        inkLight = Color(0xFF3B3A36), softLight = Color(0xFF55524B), mutedLight = Color(0xFF7A756B),
        inkDark = Color(0xFFF5EFE3), softDark = Color(0xFFD9D0BF), mutedDark = Color(0xFFA69E8E),
        glassDark = Color(0xA82A251E),
        headingFont = androidx.compose.ui.text.font.FontFamily.Cursive, backdrop = Backdrop.PAPER, scrapbook = true,
    )
    /** Neon on midnight: XP for every bucket-list tick. */
    val Arcade = Palette(
        "arcade", "Arcade", "Neon pink, cyan & XP",
        primary = Color(0xFFFF5FA2), primaryDeep = Color(0xFFD63C83),
        secondary = Color(0xFF5FE3D0), secondaryBright = Color(0xFFA7F3EA),
        tertiary = Color(0xFF8B7CFF), tertiaryLight = Color(0xFFC4BCFF),
        accent = Color(0xFFFFD84D), titleEnd = Color(0xFF5FE3D0),
        lightBase = Color(0xFFF3F0FF), lightBaseBottom = Color(0xFFE8E3FF),
        darkBase = Color(0xFF14122B), darkBaseBottom = Color(0xFF0C0A1E),
        glows = listOf(Color(0xFFFF5FA2), Color(0xFF5FE3D0), Color(0xFF8B7CFF)),
        inkLight = Color(0xFF1E1A3D), softLight = Color(0xFF3A3466), mutedLight = Color(0xFF6B6699),
        inkDark = Color(0xFFF5F3FF), softDark = Color(0xFFD4D0F5), mutedDark = Color(0xFF9A94C8),
        glassDark = Color(0xA8221E45),
        headingFont = androidx.compose.ui.text.font.FontFamily.Monospace, arcade = true,
    )
    /** Slate skies and wet green, with soft rain behind the feed. */
    val Monsoon = Palette(
        "monsoon", "Monsoon", "Slate, rain & wet green",
        primary = Color(0xFF2E6E80), primaryDeep = Color(0xFF1F4F5C),
        secondary = Color(0xFF5C8A9A), secondaryBright = Color(0xFFA9CBD6),
        tertiary = Color(0xFF3F7D5A), tertiaryLight = Color(0xFF9CC7A8),
        accent = Color(0xFF6E8FB5), titleEnd = Color(0xFF7FB3C2),
        lightBase = Color(0xFFEEF3F3), lightBaseBottom = Color(0xFFE1EAEA),
        darkBase = Color(0xFF0C1416), darkBaseBottom = Color(0xFF080E10),
        glows = listOf(Color(0xFF5C8A9A), Color(0xFF3F7D5A), Color(0xFF6E8FB5)),
        inkLight = Color(0xFF1F3B45), softLight = Color(0xFF37525B), mutedLight = Color(0xFF5E7880),
        glassDark = Color(0xA8142226),
        backdrop = Backdrop.RAIN,
    )
    /** Indigo night with a slow-twinkling sky. */
    val Stargazer = Palette(
        "stargazer", "Stargazer", "Indigo night & gold stars",
        primary = Color(0xFF5B6CF0), primaryDeep = Color(0xFF3F4FCB),
        secondary = Color(0xFF8FA2FF), secondaryBright = Color(0xFFC7D2FE),
        tertiary = Color(0xFF9B7BE0), tertiaryLight = Color(0xFFCDBDF5),
        accent = Color(0xFFF4D58D), titleEnd = Color(0xFFF4D58D),
        lightBase = Color(0xFFEEF0FB), lightBaseBottom = Color(0xFFE2E6F7),
        darkBase = Color(0xFF0B1030), darkBaseBottom = Color(0xFF070A20),
        glows = listOf(Color(0xFF5B6CF0), Color(0xFF9B7BE0), Color(0xFFF4D58D)),
        inkLight = Color(0xFF1A1F4A), softLight = Color(0xFF34396B), mutedLight = Color(0xFF646A99),
        inkDark = Color(0xFFE8EAF6), softDark = Color(0xFFC5CAE6), mutedDark = Color(0xFFA5B0D6),
        glassDark = Color(0xA8151B45),
        backdrop = Backdrop.STARS,
    )
    /** Mango, chilli and peacock, with festive bunting across the top. */
    val Bazaar = Palette(
        "bazaar", "Bazaar", "Mango, chilli & peacock",
        primary = Color(0xFFE2513B), primaryDeep = Color(0xFFB83A27),
        secondary = Color(0xFFF2A516), secondaryBright = Color(0xFFFFD27A),
        tertiary = Color(0xFF1A9E8F), tertiaryLight = Color(0xFF7FD3C8),
        accent = Color(0xFFC0367A), titleEnd = Color(0xFFF2A516),
        lightBase = Color(0xFFFFF4E0), lightBaseBottom = Color(0xFFFBE7C8),
        darkBase = Color(0xFF1C0F0A), darkBaseBottom = Color(0xFF140A06),
        glows = listOf(Color(0xFFF2A516), Color(0xFFE2513B), Color(0xFF1A9E8F)),
        inkLight = Color(0xFF5B1F12), softLight = Color(0xFF7A3420), mutedLight = Color(0xFF8C5A44),
        inkDark = Color(0xFFFFF1E0), softDark = Color(0xFFEBD3BC), mutedDark = Color(0xFFBFA08A),
        glassDark = Color(0xA82B1810),
        backdrop = Backdrop.BUNTING,
    )
    // ── Minimal: flat, quiet, one accent. ──
    private fun minimal(
        id: String, name: String, tagline: String, accent: Color, accentDeep: Color, soft: Color,
        lightBase: Color, darkBase: Color, inkL: Color, softL: Color, mutedL: Color, inkD: Color, softD: Color, mutedD: Color,
        cardL: Color, lineL: Color, cardD: Color, lineD: Color, serif: Boolean,
    ) = Palette(
        id, name, tagline,
        primary = accent, primaryDeep = accentDeep, secondary = accent, secondaryBright = soft,
        tertiary = mutedL, tertiaryLight = soft, accent = accent, titleEnd = accent,
        lightBase = lightBase, lightBaseBottom = lightBase, darkBase = darkBase, darkBaseBottom = darkBase,
        glows = listOf(lightBase, lightBase, lightBase),
        inkLight = inkL, softLight = softL, mutedLight = mutedL, inkDark = inkD, softDark = softD, mutedDark = mutedD,
        glassDark = cardD,
        headingFont = if (serif) androidx.compose.ui.text.font.FontFamily.Serif else null,
        minimal = true, cardLight = cardL, lineLight = lineL, cardDark = cardD, lineDark = lineD,
    )

    /** Warm white paper, ink and a little bronze, with serif titles. */
    val Porcelain = minimal(
        "porcelain", "Porcelain", "Warm white, ink & serif",
        accent = Color(0xFF9A6B3F), accentDeep = Color(0xFF7A5230), soft = Color(0xFFD9C3A8),
        lightBase = Color(0xFFFAF8F4), darkBase = Color(0xFF121110),
        inkL = Color(0xFF1C1B19), softL = Color(0xFF4A4741), mutedL = Color(0xFF8A857C),
        inkD = Color(0xFFF2EFEA), softD = Color(0xFFCFCAC1), mutedD = Color(0xFF8F8A81),
        cardL = Color(0xFFFFFFFF), lineL = Color(0xFFECE8E0), cardD = Color(0xFF1B1A18), lineD = Color(0xFF2B2926), serif = true,
    )
    /** True black with a champagne accent, serif titles. Best in dark mode. */
    val Onyx = minimal(
        "onyx", "Onyx", "True black & champagne",
        accent = Color(0xFFC9B07A), accentDeep = Color(0xFFA68E5A), soft = Color(0xFFE6D8B5),
        lightBase = Color(0xFFF7F6F3), darkBase = Color(0xFF0B0B0C),
        inkL = Color(0xFF151517), softL = Color(0xFF45444A), mutedL = Color(0xFF85837E),
        inkD = Color(0xFFEDEBE7), softD = Color(0xFFBDB9B1), mutedD = Color(0xFF7D7A74),
        cardL = Color(0xFFFFFFFF), lineL = Color(0xFFE6E4DF), cardD = Color(0xFF151517), lineD = Color(0xFF242426), serif = true,
    )
    val all = listOf(Lagoon, Harbour, Chai, Scrapbook, Arcade, Monsoon, Stargazer, Bazaar, Porcelain, Onyx)
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: Lagoon
}

/** AUTO: dark from sunset to sunrise where you are. SYSTEM: whatever the phone's dark mode says. */
enum class ThemeMode(val label: String) { AUTO("Auto"), SYSTEM("Phone"), LIGHT("Light"), DARK("Dark") }

/** App-wide, persisted theme choice. Reading it inside composition recomposes on change. */
object ThemeStore {
    private const val PREFS = "theme_prefs"
    var palette by mutableStateOf(Palettes.Lagoon)
        private set
    var mode by mutableStateOf(ThemeMode.AUTO)
        private set
    /** Festival touches (Diwali lights, Christmas snow…) on the backdrop. On by default. */
    var festive by mutableStateOf(true)
        private set
    /** Whether the app is drawing dark right now (set by the theme as it composes). */
    var darkNow by mutableStateOf(false)
        internal set

    fun setFestive(context: Context, on: Boolean) {
        festive = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("festive", on).apply()
    }

    /** Roughly where you are, for sunset and sunrise. Kept between launches. */
    var lat by mutableStateOf<Double?>(null)
        private set
    var lng by mutableStateOf<Double?>(null)
        private set

    fun load(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        palette = Palettes.byId(p.getString("palette", null))
        // "Auto" used to mean "follow the phone" (stored as SYSTEM); it now means sunset to sunrise.
        val stored = p.getString("mode2", null) ?: p.getString("mode", null)?.let { if (it == "SYSTEM") "AUTO" else it }
        mode = runCatching { ThemeMode.valueOf(stored ?: "AUTO") }.getOrDefault(ThemeMode.AUTO)
        festive = p.getBoolean("festive", true)
        if (p.contains("lat")) { lat = p.getFloat("lat", 0f).toDouble(); lng = p.getFloat("lng", 0f).toDouble() }
    }

    /**
     * Takes trove's look without saving it, for the companion apps (Meter Mate, Radar): they read trove's
     * palette, mode, festive touches and rough location over the trove link each time they open.
     */
    fun adopt(paletteId: String?, modeName: String?, festiveOn: Boolean, latitude: Double?, longitude: Double?) {
        palette = Palettes.byId(paletteId)
        mode = runCatching { ThemeMode.valueOf(modeName ?: "AUTO") }.getOrDefault(ThemeMode.AUTO)
        festive = festiveOn
        lat = latitude
        lng = longitude
    }

    /** What [adopt] needs, read from trove's saved choice (trove's side of the link). */
    fun saved(context: Context): Map<String, Any?> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = p.getString("mode2", null) ?: p.getString("mode", null)?.let { if (it == "SYSTEM") "AUTO" else it }
        return mapOf(
            "palette" to (p.getString("palette", null) ?: Palettes.Lagoon.id),
            "mode" to (stored ?: "AUTO"),
            "festive" to p.getBoolean("festive", true),
            "lat" to if (p.contains("lat")) p.getFloat("lat", 0f).toDouble() else null,
            "lng" to if (p.contains("lng")) p.getFloat("lng", 0f).toDouble() else null,
        )
    }

    fun noteLocation(context: Context, latitude: Double, longitude: Double) {
        lat = latitude
        lng = longitude
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat("lat", latitude.toFloat()).putFloat("lng", longitude.toFloat()).apply()
    }

    fun setPalette(context: Context, value: Palette) {
        palette = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("palette", value.id).apply()
    }

    fun setMode(context: Context, value: ThemeMode) {
        mode = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode2", value.name).apply()
    }
}

// ── Living Flow colours (accents follow the active palette) ──────────
object Flow {
    private val p get() = ThemeStore.palette

    val Indigo get() = p.primary
    val IndigoDeep get() = p.primaryDeep
    val Sky get() = p.secondary
    val Cyan get() = p.secondaryBright
    val Violet get() = p.tertiaryLight
    val Purple get() = p.tertiary
    val Pink get() = p.accent

    // Semantic colours stay fixed across themes (money, warnings, errors).
    val Emerald = Color(0xFF10B981)
    val Teal = Color(0xFF0D9488)
    val Amber = Color(0xFFF59E0B)
    val Rose = Color(0xFFF43F5E)
    val Ink = Color(0xFF0F172A)

    /** Minimal themes paint flat: every "gradient" is one solid colour. */
    private fun flat(c: Color) = Brush.linearGradient(listOf(c, c))

    /** Iridescent orb used for the Pilot button and primary AI actions. */
    val auroraSweep get() = if (p.minimal) flat(p.primary) else Brush.sweepGradient(listOf(p.primary, p.secondary, p.tertiary, p.accent, p.primary))
    val primaryGradient get() = if (p.minimal) flat(p.primaryDeep) else Brush.horizontalGradient(listOf(p.primaryDeep, p.secondary))
    val suggestGradient get() = if (p.minimal) flat(p.primary) else Brush.linearGradient(listOf(p.primary, p.secondary, p.tertiary))
    /** The money hero and money buttons: the theme's own colours, deep to bright. */
    val spendGradient get() = if (p.minimal) flat(p.primaryDeep) else Brush.linearGradient(listOf(p.primaryDeep, p.primary, p.secondary))
    val spendGlow get() = p.primary
    val lensGradient get() = Brush.verticalGradient(listOf(Color(0xFF0F172A), p.primaryDeep.copy(alpha = 0.55f).compositeOver(Color(0xFF0F172A)), Color(0xFF020617)))
    val titleGradient get() = if (p.minimal) flat(if (ThemeStore.darkNow) p.inkDark else p.inkLight) else Brush.horizontalGradient(listOf(p.primary, p.secondary, p.titleEnd))
}

private fun Color.compositeOver(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a), 1f)
}

@Immutable
data class FlowColors(
    val dark: Boolean,
    val base: Color,
    val baseBottom: Color,
    val glow1: Color,
    val glow2: Color,
    val glow3: Color,
    val glass: Color,
    val glassBorder: Color,
    val text: Color,
    val muted: Color,
    /** Between text and muted: descriptions and supporting lines you are meant to read. */
    val soft: Color,
    val chipSelected: Color,
    val onChipSelected: Color,
    val divider: Color,
)

private fun flowColors(p: Palette, dark: Boolean) = if (p.minimal) FlowColors(
    dark = dark,
    base = if (dark) p.darkBase else p.lightBase,
    baseBottom = if (dark) p.darkBaseBottom else p.lightBaseBottom,
    glow1 = Color.Transparent, glow2 = Color.Transparent, glow3 = Color.Transparent,
    glass = if (dark) p.cardDark else p.cardLight,
    glassBorder = if (dark) p.lineDark else p.lineLight,
    text = if (dark) p.inkDark else p.inkLight,
    muted = if (dark) p.mutedDark else p.mutedLight,
    soft = if (dark) p.softDark else p.softLight,
    chipSelected = if (dark) p.inkDark else p.inkLight,
    onChipSelected = if (dark) p.darkBase else p.lightBase,
    divider = if (dark) p.lineDark else p.lineLight,
) else if (dark) FlowColors(
    dark = true,
    base = p.darkBase,
    baseBottom = p.darkBaseBottom,
    glow1 = p.glows[0].copy(alpha = 0.28f),
    glow2 = p.glows[1].copy(alpha = 0.18f),
    glow3 = p.glows[2].copy(alpha = 0.16f),
    glass = p.glassDark,
    glassBorder = Color(0x1AFFFFFF),
    text = p.inkDark,
    muted = p.mutedDark,
    soft = p.softDark,
    chipSelected = p.inkDark,
    onChipSelected = Color(0xFF0F172A),
    divider = Color(0x1AFFFFFF),
) else FlowColors(
    dark = false,
    base = p.lightBase,
    baseBottom = p.lightBaseBottom,
    glow1 = p.glows[0].copy(alpha = 0.28f),
    glow2 = p.glows[1].copy(alpha = 0.24f),
    glow3 = p.glows[2].copy(alpha = 0.16f),
    glass = Color(0xB8FFFFFF),
    glassBorder = Color(0xD9FFFFFF),
    text = p.inkLight,
    muted = p.mutedLight,
    soft = p.softLight,
    chipSelected = p.inkLight,
    onChipSelected = Color.White,
    divider = Color(0x33CBD5E1),
)

val LocalFlow = staticCompositionLocalOf { flowColors(Palettes.Lagoon, false) }


private val LivingFlowShapes = Shapes(
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(30.dp)
)

/** True when the active theme mode resolves to dark. */
@Composable
fun isFlowDark(): Boolean = when (ThemeStore.mode) {
    ThemeMode.AUTO -> {
        // Re-check every minute so the app turns dark at sunset while it's open.
        val now by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
            while (true) { kotlinx.coroutines.delay(60_000); value = System.currentTimeMillis() }
        }
        SunClock.isNight(java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()), ThemeStore.lat, ThemeStore.lng)
    }
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun MindSpaceTheme(content: @Composable () -> Unit) {
    val dark = isFlowDark()
    androidx.compose.runtime.SideEffect { ThemeStore.darkNow = dark }
    val p = ThemeStore.palette
    val scheme = if (dark) darkColorScheme(
        primary = p.primary, onPrimary = Color.White, secondary = p.secondary, tertiary = p.tertiary,
        background = p.darkBase, surface = Color(0xFF111827), onSurface = Color(0xFFF8FAFC), onSurfaceVariant = Color(0xFF94A3B8),
    ) else lightColorScheme(
        primary = p.primaryDeep, onPrimary = Color.White, secondary = p.secondary, tertiary = p.tertiary,
        background = p.lightBase, surface = Color.White, onSurface = Color(0xFF0F172A), onSurfaceVariant = Color(0xFF64748B),
    )
    CompositionLocalProvider(LocalFlow provides flowColors(p, dark)) {
        MaterialTheme(
            colorScheme = scheme,
            typography = troveTypography(),
            shapes = LivingFlowShapes,
            content = content
        )
    }
}
