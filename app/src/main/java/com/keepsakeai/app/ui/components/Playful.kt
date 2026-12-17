package com.keepsakeai.app.ui.components

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.BucketList
import com.keepsakeai.app.ui.theme.Backdrop
import com.keepsakeai.app.ui.theme.Display
import com.keepsakeai.app.ui.theme.Flow
import com.keepsakeai.app.ui.theme.Gap
import com.keepsakeai.app.ui.theme.LocalFlow
import com.keepsakeai.app.ui.theme.ThemeStore
import com.keepsakeai.app.ui.theme.Ts
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** A fixed scatter of points (confetti). */
private fun scatter(n: Int, seed: Int) = Random(seed).let { r -> List(n) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }

// ── Ticking things off: confetti, a coin in Arcade, and progress ──────

/** A one-shot confetti burst. Change [key] to fire it again. */
@Composable
fun ConfettiBurst(key: Int, modifier: Modifier = Modifier) {
    if (key == 0) return
    val pieces = remember(key) { scatter(70, key) }
    val colours = listOf(Flow.Indigo, Flow.Sky, Flow.Purple, Flow.Pink, Flow.Amber)
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(1400, easing = LinearEasing)) }
    val p = progress.value
    if (p >= 1f) return
    Canvas(modifier.fillMaxSize()) {
        val origin = Offset(size.width / 2, size.height * 0.45f)
        pieces.forEachIndexed { i, (a, b, s) ->
            val angle = a * 2 * PI
            val speed = size.width * (0.35f + b * 0.45f)
            val x = origin.x + (kotlin.math.cos(angle) * speed * p).toFloat()
            val y = origin.y + (sin(angle) * speed * p).toFloat() + size.height * 0.5f * p * p // gravity
            val piece = (4 + s * 5).dp.toPx()
            rotate(p * 720f * (if (i % 2 == 0) 1 else -1), Offset(x, y)) {
                drawRect(colours[i % colours.size].copy(alpha = 1f - p), Offset(x, y), Size(piece, piece * 0.5f))
            }
        }
    }
}

/** A short two-note coin chime, for Arcade. */
fun playCoin() {
    runCatching {
        val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
        tg.startTone(ToneGenerator.TONE_PROP_ACK, 160)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tg.release() }, 400)
    }
}

/** Arcade scoring: 50 XP a tick, 10 per thing on the list; 250 XP a level. */
object Xp {
    fun points(done: Int, open: Int) = done * 50 + open * 10
    fun level(points: Int) = 1 + points / 250
    fun intoLevel(points: Int) = (points % 250) / 250f
}

/** Home card: how much of the bucket list is ticked off. Arcade shows it as level and XP. */
@Composable
fun BucketProgressCard(all: List<MemoryEntity>, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val c = LocalFlow.current
    val onList = all.filter { BucketList.canTickOff(it) }
    if (onList.isEmpty()) return
    val done = onList.count { BucketList.isDone(it) }
    val arcade = ThemeStore.palette.arcade
    val pts = Xp.points(done, onList.size - done)
    GlassCard(modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (arcade) "LEVEL ${Xp.level(pts)} · $pts XP" else "Bucket list",
                    fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text
                )
                Text(
                    if (arcade) "$done ticked off · ${onList.size - done} to go · +50 XP each" else "$done of ${onList.size} ticked off",
                    fontSize = Ts.meta, color = c.muted
                )
            }
        }
        Spacer(Modifier.height(Gap.s))
        val frac = if (arcade) Xp.intoLevel(pts) else done.toFloat() / onList.size
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(c.divider)) {
            Box(Modifier.fillMaxWidth(frac.coerceIn(0.02f, 1f)).height(8.dp).clip(RoundedCornerShape(50)).background(if (arcade) Flow.Indigo else Flow.Sky))
        }
    }
}

/** "Happy Diwali" on Home while a festival is on. */
@Composable
fun FestivalGreeting(modifier: Modifier = Modifier) {
    if (!ThemeStore.festive) return
    val f = remember { com.keepsakeai.app.delight.Festivals.today() } ?: return
    if (f.greeting.isBlank()) return
    val c = LocalFlow.current
    Text(f.greeting, fontFamily = Display, fontSize = Ts.title, fontWeight = FontWeight.Bold, color = c.text, modifier = modifier)
}

// ── The Pilot button sparkles while something new is waiting ──

@Composable
fun PilotSparkle(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "sparkle")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "spin")
    Canvas(modifier.size(size * 1.5f)) {
        val centre = Offset(this.size.width / 2, this.size.height / 2)
        val r = size.toPx() * 0.62f
        repeat(4) { i ->
            val a = 2 * PI * (phase + i / 4f)
            val tw = abs(sin(2 * PI * (phase * 2 + i / 4f)).toFloat())
            val p = centre + Offset((kotlin.math.cos(a) * r).toFloat(), (sin(a) * r).toFloat())
            val s = (2.5f + 3.5f * tw).dp.toPx()
            val col = if (i % 2 == 0) Color(0xFFFFE08A) else Color.White
            drawLine(col.copy(alpha = tw), p - Offset(s, 0f), p + Offset(s, 0f), 1.6.dp.toPx(), StrokeCap.Round)
            drawLine(col.copy(alpha = tw), p - Offset(0f, s), p + Offset(0f, s), 1.6.dp.toPx(), StrokeCap.Round)
        }
    }
}
