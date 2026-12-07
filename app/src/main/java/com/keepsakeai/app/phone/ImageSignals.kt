package com.keepsakeai.app.phone

import android.graphics.Bitmap

/**
 * Two numbers per photo, worked out on the phone from a small thumbnail:
 * - a 64-bit difference hash, so near-identical shots (bursts, re-saves, forwards) have nearly the same bits;
 * - a sharpness score (variance of the Laplacian), low for blurry shots.
 * The maths works on plain grey levels so it can be unit-tested without Android.
 */
object ImageSignals {

    /** dHash over a 9×8 grey grid (row-major, 72 values): bit set when a pixel is brighter than its right neighbour. */
    fun dHash(grey9x8: IntArray): Long {
        require(grey9x8.size == 72)
        var h = 0L
        var bit = 0
        for (y in 0 until 8) for (x in 0 until 8) {
            if (grey9x8[y * 9 + x] > grey9x8[y * 9 + x + 1]) h = h or (1L shl bit)
            bit++
        }
        return h
    }

    fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Variance of the 4-neighbour Laplacian over a w×h grey image. */
    fun sharpness(grey: IntArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        var sum = 0.0
        var sq = 0.0
        var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val lap = 4 * grey[i] - grey[i - 1] - grey[i + 1] - grey[i - w] - grey[i + w]
            sum += lap; sq += lap.toDouble() * lap; n++
        }
        val mean = sum / n
        return (sq / n - mean * mean).toFloat()
    }

    fun grey(b: Bitmap): IntArray {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return IntArray(px.size) { i ->
            val c = px[i]
            ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        }
    }

    /** Hash and sharpness from any decoded bitmap (it is scaled down here; the caller recycles it). */
    fun of(b: Bitmap): Pair<Long, Float> {
        val small = Bitmap.createScaledBitmap(b, 9, 8, true)
        val hash = dHash(grey(small))
        if (small != b) small.recycle()
        val w = 160
        val h = (b.height * w / b.width.coerceAtLeast(1)).coerceIn(40, 320)
        val mid = Bitmap.createScaledBitmap(b, w, h, true)
        val sharp = sharpness(grey(mid), w, h)
        if (mid != b) mid.recycle()
        return hash to sharp
    }
}
