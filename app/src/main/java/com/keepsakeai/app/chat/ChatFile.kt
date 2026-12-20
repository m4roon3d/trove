package com.keepsakeai.app.chat

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.zip.ZipInputStream

/** Reads a shared chat export: the .txt itself, or the first .txt inside a .zip. Returns (file name, text), capped at 3 MB. */
object ChatFile {
    private const val MAX = 3 * 1024 * 1024

    fun read(context: Context, uri: Uri, type: String): Pair<String?, String>? = runCatching {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            if (type == "application/zip" || name?.endsWith(".zip", true) == true) {
                val zip = ZipInputStream(input)
                var e = zip.nextEntry
                var found: String? = null
                while (e != null && found == null) {
                    if (!e.isDirectory && e.name.endsWith(".txt", true)) found = String(zip.readNBytesCompat(MAX), Charsets.UTF_8)
                    e = zip.nextEntry
                }
                found
            } else String(input.readNBytesCompat(MAX), Charsets.UTF_8)
        } ?: return null
        name to text
    }.getOrNull()

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
