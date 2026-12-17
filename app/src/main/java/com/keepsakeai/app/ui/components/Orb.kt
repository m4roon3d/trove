package com.keepsakeai.app.ui.components

import androidx.compose.ui.graphics.nativeCanvas

import androidx.compose.ui.graphics.drawscope.drawIntoCanvas

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import com.keepsakeai.app.ui.theme.Ts
import com.keepsakeai.app.ui.theme.Gap
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.LocalFlow

/** Round icon button with the iridescent aurora fill. */
@Composable
fun AuroraOrb(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 58.dp,
    /** A word engraved along the button's lower rim (the app's name on the Pilot button). */
    engrave: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(modifier = modifier.springPress(interaction), contentAlignment = Alignment.Center) {
        // Something new is waiting in Pilot: a little sparkle around the button.
        if (com.keepsakeai.app.delight.NewForYou.unseen > 0) PilotSparkle(size, Modifier.align(Alignment.Center))
        if (com.keepsakeai.app.ui.theme.ThemeStore.palette.steam) {
            ChaiSteam(Modifier.align(Alignment.TopCenter).offset(y = -(size * 0.55f)).size(size * 0.7f, size * 0.6f))
        }
        Box(
            modifier = Modifier
                .size(size)
                .shadow(16.dp, CircleShape, ambientColor = Flow.Indigo, spotColor = Flow.Sky)
                .clip(CircleShape)
                .background(Flow.auroraSweep)
                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                .clickable(interaction, null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (engrave == null) Icon(icon, contentDescription, tint = Color.White, modifier = Modifier.size(size * 0.42f))
            else {
                Icon(icon, contentDescription, tint = Color.White, modifier = Modifier.size(size * 0.36f).offset(y = -(size * 0.06f)))
                EngravedRim(engrave, Modifier.matchParentSize())
            }
        }
    }
}

/**
 * Text cut into the bottom of a round button: drawn along the rim, with a dark edge above and a light edge below,
 * the way an engraving catches the light.
 */
@Composable
private fun EngravedRim(text: String, modifier: Modifier) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.Canvas(modifier) {
        val textPx = with(density) { (size.minDimension / 6.4f).toSp().toPx() }
        val r = size.minDimension / 2f - textPx * 1.05f
        val path = android.graphics.Path().apply {
            // The lower arc, drawn left to right (from 160° back to 20°) so the letters stand upright inside the rim.
            // arcTo keeps that direction; addArc with a negative sweep doesn't, which put the word up the side.
            arcTo(android.graphics.RectF(center.x - r, center.y - r, center.x + r, center.y + r), 160f, -140f, true)
        }
        fun paint(color: Int) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = textPx
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            letterSpacing = 0.18f
            // Centred on the arc by Android itself (so no extra offset along the path).
            textAlign = android.graphics.Paint.Align.CENTER
        }
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            val lift = textPx * 0.07f
            nc.drawTextOnPath(text, path, 0f, textPx * 0.35f - lift, paint(android.graphics.Color.argb(110, 0, 0, 0)))   // shadow in the cut
            nc.drawTextOnPath(text, path, 0f, textPx * 0.35f + lift, paint(android.graphics.Color.argb(90, 255, 255, 255))) // light on the lower lip
            nc.drawTextOnPath(text, path, 0f, textPx * 0.35f, paint(android.graphics.Color.argb(225, 255, 255, 255)))
        }
    }
}

/** Three soft wisps of steam drifting up and fading, like a cup of chai. */
@Composable
private fun ChaiSteam(modifier: Modifier) {
    val c = LocalFlow.current
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "steam")
    val phase by t.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase"
    )
    val tint = if (c.dark) Color.White else c.muted
    androidx.compose.foundation.Canvas(modifier) {
        listOf(0.25f, 0.5f, 0.75f).forEachIndexed { i, x ->
            val p = (phase + i / 3f) % 1f // each wisp is a third of a cycle apart
            val alpha = (if (p < 0.3f) p / 0.3f else (1f - p) / 0.7f) * 0.55f
            val baseY = size.height * (1f - p * 0.6f)
            val cx = size.width * x
            val sway = size.width * 0.08f
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(cx, baseY)
                cubicTo(cx - sway, baseY - size.height * 0.15f, cx + sway, baseY - size.height * 0.3f, cx, baseY - size.height * 0.42f)
            }
            drawPath(path, tint.copy(alpha = alpha.coerceIn(0f, 1f)), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}
