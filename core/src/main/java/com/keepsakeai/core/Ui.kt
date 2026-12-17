package com.keepsakeai.core

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** trove's quiet minimal looks: Porcelain (warm white, ink, bronze) by day and Onyx (true black, champagne) by night. */
object Look {
    val porcelain = lightColorScheme(
        primary = Color(0xFF9A6B3F), onPrimary = Color.White,
        primaryContainer = Color(0xFFF1E6D8), onPrimaryContainer = Color(0xFF3B2814),
        secondary = Color(0xFF4A4741), background = Color(0xFFFAF8F4), onBackground = Color(0xFF1C1B19),
        surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1C1B19), surfaceVariant = Color(0xFFF3F0EA),
        onSurfaceVariant = Color(0xFF8A857C), outline = Color(0xFFECE8E0), error = Color(0xFFB3261E),
    )
    val onyx = darkColorScheme(
        primary = Color(0xFFC9B07A), onPrimary = Color(0xFF1A1508),
        primaryContainer = Color(0xFF2A2417), onPrimaryContainer = Color(0xFFE6D8B5),
        secondary = Color(0xFFBDB9B1), background = Color(0xFF0B0B0C), onBackground = Color(0xFFEDEBE7),
        surface = Color(0xFF151517), onSurface = Color(0xFFEDEBE7), surfaceVariant = Color(0xFF1C1C1F),
        onSurfaceVariant = Color(0xFF7D7A74), outline = Color(0xFF242426), error = Color(0xFFF2B8B5),
    )
    val good = Color(0xFF3F8A5A)
    val warn = Color(0xFFC08A1E)
    val bad = Color(0xFFC0473A)
}

@Composable
fun LookTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val base = MaterialTheme.typography
    val serif = FontFamily.Serif
    MaterialTheme(
        colorScheme = if (dark) Look.onyx else Look.porcelain,
        typography = base.copy(
            headlineMedium = TextStyle(fontFamily = serif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp),
            titleLarge = TextStyle(fontFamily = serif, fontWeight = FontWeight.SemiBold, fontSize = 21.sp),
            titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        ),
    ) { Surface(color = MaterialTheme.colorScheme.background, content = content) }
}

/** A flat card with a hairline edge, as in trove's minimal looks. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) { Column(Modifier.padding(16.dp), content = content) }  // Surface passes the modifier's height through
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier.padding(top = 20.dp, bottom = 8.dp, start = 4.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.2.sp,
    )
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A small coloured label like "12 days" or "Ended". */
@Composable
fun Chip(text: String, color: Color) {
    Text(
        text, Modifier.background(color.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
        color = color, style = MaterialTheme.typography.labelMedium,
    )
}

/** A strip saying whether trove is linked, with a way to open it. */
@Composable
fun TroveStrip(link: TroveLink, linkedText: String, missingText: String) {
    val ok = link.available()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
            .clickable(enabled = ok) { link.open() }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (ok) "◆" else "◇", color = MaterialTheme.colorScheme.primary)
        Muted(if (ok) linkedText else missingText, Modifier.weight(1f))
        if (ok) Text("Open", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}
