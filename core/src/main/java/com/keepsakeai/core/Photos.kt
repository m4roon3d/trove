package com.keepsakeai.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

/** Camera files and photo shrinking for the companion apps. */
object Photos {
    private fun dir(context: Context) = File(context.filesDir, "photos").apply { mkdirs() }

    /** A new file for the camera to write, and the content uri to hand it. */
    fun newCameraFile(context: Context, prefix: String): Pair<File, Uri> {
        val f = File(dir(context), "${prefix}_${System.currentTimeMillis()}.jpg")
        return f to FileProvider.getUriForFile(context, "${context.packageName}.photos", f)
    }

    /** Copies a picked photo into the app's own folder (as a shrunk JPEG) and returns the file. */
    fun keep(context: Context, uri: Uri, prefix: String): File? = runCatching {
        val bytes = jpeg(context, uri, 1600) ?: return null
        File(dir(context), "${prefix}_${System.currentTimeMillis()}.jpg").apply { writeBytes(bytes) }
    }.getOrNull()

    /** The photo as an upright JPEG no larger than [maxSide] px, for Gemini. */
    fun jpeg(context: Context, uri: Uri, maxSide: Int = 1600): ByteArray? = runCatching {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rotation = cr.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation.toFloat()) }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }.getOrNull()

    fun jpeg(file: File, maxSide: Int = 1600): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = ExifInterface(file.path).rotationDegrees
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation.toFloat()) }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }.getOrNull()
}
