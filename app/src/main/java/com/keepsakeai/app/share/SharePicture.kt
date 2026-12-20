package com.keepsakeai.app.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.ui.theme.ThemeStore
import java.io.File

/** A card as a clean, themed picture to send on WhatsApp or anywhere: cover photo, title and the useful lines. */
object SharePicture {
    private const val W = 1080
    private const val PAD = 84f

    /** The text worth showing: a trip's plan, else the card's own words. */
    fun bodyOf(m: MemoryEntity): String {
        com.keepsakeai.app.travel.Trips.plan(m)?.let { return it }
        val own = com.keepsakeai.app.explore.Explorations.split(m.rawContent).first.trim()
        return listOf(m.aiSummary.trim(), own).filter { it.isNotBlank() }.distinct()
            .joinToString("\n\n").ifBlank { m.title }
    }

    fun render(context: Context, title: String, body: String, photo: String?): File {
        val p = ThemeStore.palette
        val bg1 = (if (p.minimal) p.darkBase else p.primaryDeep).toArgb()
        val bg2 = (if (p.minimal) p.darkBaseBottom else p.secondary).toArgb()
        val textColor = android.graphics.Color.WHITE
        val lines = ShareText.lines(body)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = 68f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; alpha = 230; textSize = 38f }
        val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = 42f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val inner = (W - 2 * PAD).toInt()
        fun layout(t: String, paint: TextPaint, width: Int = inner) = StaticLayout.Builder.obtain(t, 0, t.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(8f, 1f).build()

        val cover = photo?.let { loadPhoto(context, it, W) }
        val coverH = cover?.let { (W * 0.62f).toInt() } ?: 0
        val titleL = layout(ShareText.clean(title), titlePaint)
        val blocks = lines.map { l ->
            when {
                l.text.isEmpty() -> null
                l.heading -> layout(l.text, headPaint)
                l.bullet -> layout(l.text, bodyPaint, inner - 44)
                else -> layout(l.text, bodyPaint)
            }
        }
        val bodyH = lines.zip(blocks).sumOf { (l, b) -> (b?.height ?: 22) + if (l.heading) 26 else 14 }
        val h = (coverH + PAD + titleL.height + 40 + bodyH + PAD + 70).toInt().coerceIn(900, 4200)

        val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawRect(0f, 0f, W.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), h.toFloat(), bg1, bg2, Shader.TileMode.CLAMP) })
        if (cover != null) {
            val src = centerCrop(cover, W, coverH)
            cv.drawBitmap(src, 0f, 0f, null)
            // Fade the photo into the background so the title reads.
            cv.drawRect(0f, coverH * 0.55f, W.toFloat(), coverH.toFloat(), Paint().apply {
                shader = LinearGradient(0f, coverH * 0.55f, 0f, coverH.toFloat(), android.graphics.Color.TRANSPARENT, bg1, Shader.TileMode.CLAMP)
            })
        }
        var y = coverH + PAD
        cv.save(); cv.translate(PAD, y); titleL.draw(cv); cv.restore()
        y += titleL.height + 40
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; alpha = 200 }
        lines.zip(blocks).forEach { (l, b) ->
            if (b == null) { y += 22; return@forEach }
            if (l.heading) y += 12
            if (l.bullet) {
                cv.drawCircle(PAD + 10, y + bodyPaint.textSize * 0.62f, 7f, dot)
                cv.save(); cv.translate(PAD + 44, y); b.draw(cv); cv.restore()
            } else { cv.save(); cv.translate(PAD, y); b.draw(cv); cv.restore() }
            y += b.height + if (l.heading) 14 else 14
        }
        val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; alpha = 140; textSize = 28f }
        cv.drawText("kept with trove", PAD, h - 48f, foot)

        val dir = File(context.cacheDir, "shares").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
        val file = File(dir, "trove_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return file
    }

    /** Draws off the main thread, then opens the share sheet. */
    suspend fun share(context: Context, m: MemoryEntity) {
        val photo = m.photoUrisCsv.split(",").map { it.trim() }.firstOrNull { it.isNotBlank() }
        val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { render(context, m.title, bodyOf(m), photo) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share as a picture").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun loadPhoto(context: Context, s: String, target: Int): Bitmap? = runCatching {
        val uri = if (s.startsWith("/")) Uri.fromFile(File(s)) else Uri.parse(s)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target) sample *= 2
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()

    private fun centerCrop(b: Bitmap, w: Int, h: Int): Bitmap {
        val scale = maxOf(w.toFloat() / b.width, h.toFloat() / b.height)
        val sw = (w / scale).toInt().coerceAtMost(b.width); val sh = (h / scale).toInt().coerceAtMost(b.height)
        val x = (b.width - sw) / 2; val y = (b.height - sh) / 2
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, android.graphics.Rect(x, y, x + sw, y + sh), RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
