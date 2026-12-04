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

// ── Backdrops: something alive behind the feed ─────────────────────────

/** A fixed scatter of points, so drops and stars stay put between frames. */
private fun scatter(n: Int, seed: Int) = Random(seed).let { r -> List(n) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }

@Composable
fun BackdropFx(modifier: Modifier = Modifier) {
    when (ThemeStore.palette.backdrop) {
        Backdrop.RAIN -> Rain(modifier)
        Backdrop.STARS -> Stars(modifier)
        Backdrop.BUNTING -> Bunting(modifier)
        Backdrop.PAPER -> Paper(modifier)
        Backdrop.NONE -> Unit
    }
}

@Composable
private fun Rain(modifier: Modifier) {
    val c = LocalFlow.current
    val drops = remember { scatter(46, 7) }
    val t = rememberInfiniteTransition(label = "rain")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "fall")
    val tint = (if (c.dark) Color.White else Flow.Sky).copy(alpha = if (c.dark) 0.16f else 0.22f)
    Canvas(modifier.fillMaxSize()) {
        val len = 14.dp.toPx()
        drops.forEach { (x, y, speed) ->
            val p = (y + phase * (0.7f + speed * 0.6f)) % 1f
            val top = Offset(size.width * x, size.height * p)
            drawLine(tint, top, top + Offset(-len * 0.25f, len), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun Stars(modifier: Modifier) {
    val c = LocalFlow.current
    val stars = remember { scatter(60, 11) }
    val t = rememberInfiniteTransition(label = "stars")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "twinkle")
    val gold = Flow.Pink // Stargazer's accent is starlight gold
    Canvas(modifier.fillMaxSize()) {
        stars.forEachIndexed { i, (x, y, s) ->
            val twinkle = 0.25f + 0.75f * abs(sin(2 * PI * (phase + s)).toFloat())
            val colour = if (i % 3 == 0) gold else Color.White
            val a = twinkle * (if (c.dark) 0.85f else 0.35f)
            drawCircle(if (c.dark) colour.copy(alpha = a) else Flow.Purple.copy(alpha = a), radius = (0.8f + s * 1.6f).dp.toPx(), center = Offset(size.width * x, size.height * y * 0.9f))
        }
    }
}

@Composable
private fun Bunting(modifier: Modifier) {
    val colours = listOf(Flow.Indigo, Flow.Sky, Flow.Purple, Flow.Pink)
    Canvas(modifier.fillMaxSize()) {
        val top = 30.dp.toPx()
        val sag = 18.dp.toPx()
        val flagW = 22.dp.toPx()
        val flagH = 26.dp.toPx()
        val count = (size.width / (flagW * 1.15f)).toInt()
        fun yAt(x: Float) = top + sag * (1f - ((2 * x / size.width) - 1f).let { it * it })
        val string = Path().apply { moveTo(0f, top); quadraticTo(size.width / 2, top + sag * 2, size.width, top) }
        drawPath(string, Color(0x55000000), style = Stroke(1.dp.toPx()))
        repeat(count) { i ->
            val x = (i + 0.5f) * size.width / count
            val y = yAt(x)
            val flag = Path().apply { moveTo(x - flagW / 2, y); lineTo(x + flagW / 2, y); lineTo(x, y + flagH); close() }
            drawPath(flag, colours[i % colours.size].copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun Paper(modifier: Modifier) {
    val c = LocalFlow.current
    val line = (if (c.dark) Color.White else Flow.Indigo).copy(alpha = 0.06f)
    Canvas(modifier.fillMaxSize()) {
        val gap = 28.dp.toPx()
        var y = gap * 3
        while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += gap }
        drawLine(Flow.Pink.copy(alpha = 0.12f), Offset(36.dp.toPx(), 0f), Offset(36.dp.toPx(), size.height), 1.dp.toPx())
    }
}

// ── Scrapbook cards: a little crooked, with tape on top ────────────────

/** Tilts the card a touch and tapes it down. A no-op outside the Scrapbook theme. */
@Composable
fun Modifier.scrapbookCard(): Modifier {
    if (!ThemeStore.palette.scrapbook) return this
    val tilt = remember { (Random.nextInt(-3, 4)) * 0.35f }
    val tape = Flow.Cyan.copy(alpha = 0.55f) // Scrapbook's secondaryBright is tape yellow
    return this
        .graphicsLayer { rotationZ = tilt }
        .drawWithContent {
            drawContent()
            val w = 46.dp.toPx()
            val h = 14.dp.toPx()
            rotate(-tilt * 4, Offset(size.width / 2, 0f)) {
                drawRect(tape, Offset(size.width / 2 - w / 2, -h / 2), Size(w, h))
            }
        }
}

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
