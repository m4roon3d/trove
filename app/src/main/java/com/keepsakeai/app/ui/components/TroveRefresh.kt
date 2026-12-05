package com.keepsakeai.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.LocalFlow
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Pull-to-refresh with trove's own animation: a gem that grows and spins as you pull, then orbits while it gathers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TroveRefreshBox(isRefreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = modifier, state = state,
        indicator = { TroveRefreshIndicator(state, isRefreshing, Modifier.align(Alignment.TopCenter)) },
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TroveRefreshIndicator(state: PullToRefreshState, refreshing: Boolean, modifier: Modifier) {
    val c = LocalFlow.current
    val pull = state.distanceFraction
    if (pull <= 0f && !refreshing) return
    val haptics = LocalHapticFeedback.current
    var armed by remember { mutableStateOf(false) }
    // A little tick when you've pulled far enough.
    LaunchedEffect(pull >= 1f) {
        if (pull >= 1f && !armed && !refreshing) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        armed = pull >= 1f
    }
    val spin = rememberInfiniteTransition(label = "refresh")
    val turn by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "turn")
    val breathe by spin.animateFloat(0.92f, 1.08f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "breathe")

    val f = if (refreshing) 1f else min(pull, 1.4f)
    val grow = if (refreshing) breathe else (0.4f + 0.6f * min(f, 1f)) * (1f + 0.08f * (f - 1f).coerceAtLeast(0f))
    val angle = if (refreshing) turn else f * 300f
    val dots = listOf(Flow.Indigo, Flow.Sky, Flow.Pink)

    Column(modifier.offset(y = (min(f, 1.2f) * 72).dp - 24.dp).alpha(min(1f, f * 1.6f)), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            // Three sparks orbiting the gem; they spread out as you pull.
            Canvas(Modifier.size(56.dp).rotate(angle)) {
                val r = size.minDimension / 2f * (0.55f + 0.4f * min(f, 1f))
                dots.forEachIndexed { i, col ->
                    val a = Math.toRadians((i * 120).toDouble())
                    drawCircle(col, radius = 3.2.dp.toPx(), center = center + Offset((r * cos(a)).toFloat(), (r * sin(a)).toFloat()))
                }
                drawCircle(Color.White.copy(alpha = 0.18f), radius = r, style = Stroke(width = 1.dp.toPx()))
            }
            // The gem: a faceted diamond in the theme's aurora colours.
            Canvas(Modifier.size(26.dp).scale(grow).rotate(-angle / 3f)) {
                val w = size.width; val h = size.height
                val gem = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.5f, 0f); lineTo(w, h * 0.38f); lineTo(w * 0.5f, h); lineTo(0f, h * 0.38f); close()
                }
                drawPath(gem, Flow.auroraSweep)
                drawPath(gem, Color.White.copy(alpha = 0.5f), style = Stroke(width = 1.dp.toPx()))
                // Facets
                drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, h * 0.38f), Offset(w, h * 0.38f), strokeWidth = 1.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.35f), Offset(w * 0.5f, 0f), Offset(w * 0.5f, h), strokeWidth = 0.8.dp.toPx())
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.6f), Color.Transparent), center = Offset(w * 0.35f, h * 0.25f), radius = w * 0.3f),
                    radius = w * 0.3f, center = Offset(w * 0.35f, h * 0.25f))
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            when {
                refreshing -> "gathering your trove…"
                pull >= 1f -> "let go to refresh"
                else -> "pull to refresh"
            },
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.muted
        )
    }
}
