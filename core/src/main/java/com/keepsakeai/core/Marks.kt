package com.keepsakeai.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The companion apps' own logos, drawn as app-icon tiles. Same geometry as their launcher icons
 * (res/drawable/ic_launcher_*.xml in each app), on the icons' 108-unit grid, of which the middle 72 show.
 */
private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

private fun DrawScope.tile(top: Color, mid: Color, bottom: Color, art: DrawScope.() -> Unit) {
    val s = size.width
    drawRoundRect(
        Brush.radialGradient(0f to top, 0.6f to mid, 1f to bottom, center = Offset(s * 0.2f, s * 0.08f), radius = s * 1.25f),
        cornerRadius = CornerRadius(s * 0.28f),
    )
    withTransform({ scale(s / 72f, s / 72f, Offset.Zero); translate(-18f, -18f) }, art)
}

/** Meter Mate: a gauge running teal to amber to orange, a needle, and a bolt, on indigo night. */
@Composable
fun MeterMark(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val arc = remember { path("M36.68,65 A20,20 0 1,1 71.32,65") }
    val needle = remember { path("M52.4,53.4 L64.6,44.4 L55.6,56.6 Z") }
    val bolt = remember { path("M55.6,62.5 L50.2,70.2 L53.7,70.2 L52.3,77 L57.8,68.8 L54.3,68.8 Z") }
    Canvas(modifier.size(size)) {
        tile(Color(0xFF2B2F6B), Color(0xFF14163A), Color(0xFF0A0B22)) {
            drawCircle(Brush.radialGradient(listOf(Color(0x59FBBF24), Color.Transparent), Offset(54f, 55f), 30f), 30f, Offset(54f, 55f))
            drawPath(arc, Color(0x1FFFFFFF), style = Stroke(9f, cap = StrokeCap.Round))
            drawPath(
                arc,
                Brush.horizontalGradient(0f to Color(0xFF2DD4BF), 0.55f to Color(0xFFFBBF24), 1f to Color(0xFFF97316), startX = 34f, endX = 74f),
                style = Stroke(5.5f, cap = StrokeCap.Round),
            )
            drawPath(needle, Color.White)
            drawCircle(Color.White, 3.4f, Offset(54f, 55f))
            drawCircle(Color(0xFF14163A), 1.4f, Offset(54f, 55f))
            drawPath(bolt, Color(0xFFFBBF24))
        }
    }
}

/** Radar: a shield (the cover you have) holding a radar sweep with a blip (something coming up), on deep green. */
@Composable
fun RadarMark(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val shield = remember { path("M54,31 L74,38.5 L74,54 C74,66.5 65.5,75.5 54,81 C42.5,75.5 34,66.5 34,54 L34,38.5 Z") }
    val sweep = remember { path("M54,56 L54,44.5 A11.5,11.5 0 0,1 64.6,51.6 Z") }
    Canvas(modifier.size(size)) {
        tile(Color(0xFF0F4A3C), Color(0xFF072A22), Color(0xFF031712)) {
            drawPath(shield, Color(0x1A6EE7B7))
            drawPath(
                shield,
                Brush.linearGradient(listOf(Color(0xFF6EE7B7), Color(0xFF22C55E)), Offset(35f, 32f), Offset(73f, 80f)),
                style = Stroke(3.4f, join = StrokeJoin.Round),
            )
            val ring = Color(0x73D1FAE5)
            drawCircle(ring, 11.5f, Offset(54f, 56f), style = Stroke(1.5f))
            drawCircle(ring, 5.5f, Offset(54f, 56f), style = Stroke(1.5f))
            drawPath(sweep, Brush.linearGradient(listOf(Color(0xE6A7F3D0), Color(0x26A7F3D0)), Offset(54f, 45f), Offset(64f, 56f)))
            drawCircle(Color(0xFFECFDF5), 1.6f, Offset(54f, 56f))
            drawCircle(Color(0xFFFDE047), 2.3f, Offset(60.6f, 49.4f))
        }
    }
}
