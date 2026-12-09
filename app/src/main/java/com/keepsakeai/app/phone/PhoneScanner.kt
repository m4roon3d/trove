package com.keepsakeai.app.phone

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.capture.MediaMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume

/** Folders you picked for trove to read (Downloads, Documents…). Kept as persisted system-picker grants. */
object PhoneFolders {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("phone_files", Context.MODE_PRIVATE)

    fun all(c: Context): List<Uri> = prefs(c).getStringSet("folders", emptySet()).orEmpty().map { Uri.parse(it) }

    fun add(c: Context, tree: Uri) {
        runCatching {
            c.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        prefs(c).edit().putStringSet("folders", all(c).map { it.toString() }.toSet() + tree.toString()).apply()
    }

    fun remove(c: Context, tree: Uri) {
        runCatching { c.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs(c).edit().putStringSet("folders", all(c).map { it.toString() }.toSet() - tree.toString()).apply()
    }

    /** "Download" or "Documents/Bills", for showing the folder. */
    fun label(tree: Uri): String = runCatching {
        DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifBlank { "Phone storage" }
    }.getOrDefault("Folder")

    /** Single files you picked (e.g. PDFs straight in Download, which the folder picker won't hand over). */
    fun files(c: Context): List<Uri> = prefs(c).getStringSet("files", emptySet()).orEmpty().map { Uri.parse(it) }

    fun addFiles(c: Context, uris: List<Uri>) {
        uris.forEach { u -> runCatching { c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        prefs(c).edit().putStringSet("files", files(c).map { it.toString() }.toSet() + uris.map { it.toString() }).apply()
    }

    fun forgetFiles(c: Context, uris: Collection<String>) {
        prefs(c).edit().putStringSet("files", files(c).map { it.toString() }.toSet() - uris.toSet()).apply()
    }

    fun lastScan(c: Context) = prefs(c).getLong("last_scan", 0L)
    fun markScanned(c: Context) = prefs(c).edit().putLong("last_scan", System.currentTimeMillis()).apply()
}

/** Reads the phone into the index: what's there, then (a batch at a time) where and when, the text, and the picture signals. */
object PhoneScanner {
    private val lock = Mutex()

    /** Permissions to ask for: photos and videos, and music, in the way this Android version names them. */
    fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    } + if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION) else emptyArray()

    /** Without this Android hides where photos were taken, so no places and no trip albums. */
    fun hasPhotoPlaces(c: Context) = MediaMeta.canReadPhotoLocation(c)

    private fun granted(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    /** Full access to photos and videos. */
    fun hasMedia(c: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) granted(c, Manifest.permission.READ_MEDIA_IMAGES) else granted(c, Manifest.permission.READ_EXTERNAL_STORAGE)

    /** Android 14+: only some photos were shared with trove. */
    fun hasPartialMedia(c: Context): Boolean =
        Build.VERSION.SDK_INT >= 34 && !hasMedia(c) && granted(c, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

    private fun hasAudio(c: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) granted(c, Manifest.permission.READ_MEDIA_AUDIO) else granted(c, Manifest.permission.READ_EXTERNAL_STORAGE)

    /** "All files access" (Android 11+): lets trove read Download and Documents directly. */
    fun hasAllFiles(): Boolean = Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()

    /** The settings page where you switch on "All files access" for trove. */
    fun allFilesSettings(c: Context): Intent? = if (Build.VERSION.SDK_INT >= 30)
        Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + c.packageName)) else null

    /** The only folders trove reads with "All files access". */
    fun allFilesRoots(): List<java.io.File> = listOf(android.os.Environment.DIRECTORY_DOWNLOADS, android.os.Environment.DIRECTORY_DOCUMENTS)
        .map { @Suppress("DEPRECATION") android.os.Environment.getExternalStoragePublicDirectory(it) }

    /** One pass: list what's on the phone, then enrich up to [budget] files. Safe to call often; only one runs at a time. */
    suspend fun run(app: MindSpaceApp, budget: Int = 300, onProgress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        lock.withLock {
            val dao = PhoneIndexDb.get(app).dao()
            onProgress("looking through your phone…")
            listMedia(app, dao)
            listFolders(app, dao)
            listAllFiles(app, dao)
            listPicked(app, dao)
            PhoneFolders.markScanned(app)
            enrich(app, dao, budget, onProgress)
        }
    }

    // ── What's there ───────────────────────────────────────────────

    private suspend fun listMedia(c: Context, dao: PhoneDao) {
        val canVisual = hasMedia(c) || hasPartialMedia(c)
        if (!canVisual && !hasAudio(c)) return
        val seen = mutableListOf<PhoneFile>()
        if (canVisual) {
            seen += query(c, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "photo")
            seen += query(c, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video")
        }
        if (hasAudio(c)) seen += query(c, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "audio")
        sync(dao, "media", seen)
    }

    private fun query(c: Context, collection: Uri, kind: String): List<PhoneFile> {
        val out = mutableListOf<PhoneFile>()
        val cols = buildList {
            add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.DISPLAY_NAME); add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE); add(MediaStore.MediaColumns.DATE_MODIFIED); add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.WIDTH); add(MediaStore.MediaColumns.HEIGHT)
            add(if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA)
            if (Build.VERSION.SDK_INT >= 29) { add(MediaStore.MediaColumns.DATE_TAKEN); add(MediaStore.MediaColumns.DURATION) }
        }.toTypedArray()
        runCatching {
            c.contentResolver.query(collection, cols, null, null, null)?.use { cur ->
                fun idx(n: String) = cur.getColumnIndex(n)
                val iId = idx(MediaStore.MediaColumns._ID); val iName = idx(MediaStore.MediaColumns.DISPLAY_NAME)
                val iMime = idx(MediaStore.MediaColumns.MIME_TYPE); val iSize = idx(MediaStore.MediaColumns.SIZE)
                val iMod = idx(MediaStore.MediaColumns.DATE_MODIFIED); val iAdded = idx(MediaStore.MediaColumns.DATE_ADDED)
                val iW = idx(MediaStore.MediaColumns.WIDTH); val iH = idx(MediaStore.MediaColumns.HEIGHT)
                val iPath = idx(if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA)
                val iTaken = if (Build.VERSION.SDK_INT >= 29) idx(MediaStore.MediaColumns.DATE_TAKEN) else -1
                val iDur = if (Build.VERSION.SDK_INT >= 29) idx(MediaStore.MediaColumns.DURATION) else -1
                while (cur.moveToNext()) {
                    val id = cur.getLong(iId)
                    val name = if (iName >= 0) cur.getString(iName).orEmpty() else ""
                    val mod = if (iMod >= 0) cur.getLong(iMod) * 1000 else 0L
                    val added = if (iAdded >= 0) cur.getLong(iAdded) * 1000 else 0L
                    val taken = if (iTaken >= 0) cur.getLong(iTaken) else 0L
                    val rawPath = if (iPath >= 0) cur.getString(iPath).orEmpty() else ""
                    val folder = if (Build.VERSION.SDK_INT >= 29) rawPath.trimEnd('/')
                    else rawPath.substringBeforeLast('/').substringAfter("/0/", rawPath.substringBeforeLast('/'))
                    out += PhoneFile(
                        uri = ContentUris.withAppendedId(collection, id).toString(), kind = kind, name = name, folder = folder,
                        mime = if (iMime >= 0) cur.getString(iMime).orEmpty() else "",
                        size = if (iSize >= 0) cur.getLong(iSize) else 0L,
                        takenAt = taken.takeIf { it > 0 } ?: mod.takeIf { it > 0 } ?: added,
                        modifiedAt = mod, source = "media",
                        width = if (iW >= 0) cur.getInt(iW) else 0, height = if (iH >= 0) cur.getInt(iH) else 0,
                        durationMs = if (iDur >= 0) cur.getLong(iDur) else 0L,
                    )
                }
            }
        }
        return out
    }

    private suspend fun listFolders(c: Context, dao: PhoneDao) {
        val trees = PhoneFolders.all(c)
        // Photos and videos come from the gallery when trove may read it, so the same file isn't listed twice.
        val skipMedia = hasMedia(c)
        val seen = mutableListOf<PhoneFile>()
        trees.forEach { tree ->
            runCatching { walk(c, tree, DocumentsContract.getTreeDocumentId(tree), PhoneFolders.label(tree), 0, seen, skipMedia) }
        }
        sync(dao, "folder", seen)
    }

    private fun walk(c: Context, tree: Uri, docId: String, path: String, depth: Int, out: MutableList<PhoneFile>, skipMedia: Boolean) {
        if (depth > 6 || out.size > 8000) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val dirs = mutableListOf<Pair<String, String>>()
        c.contentResolver.query(children, cols, null, null, null)?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.getString(0) ?: continue
                val name = cur.getString(1).orEmpty()
                val mime = cur.getString(2).orEmpty()
                if (name.startsWith(".")) continue
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { dirs += id to name; continue }
                val kind = PhoneKinds.kindOf(mime, name)
                if (skipMedia && kind != "doc") continue
                val mod = if (cur.isNull(4)) 0L else cur.getLong(4)
                out += PhoneFile(
                    uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(), kind = kind, name = name, folder = path,
                    mime = mime, size = if (cur.isNull(3)) 0L else cur.getLong(3), takenAt = mod, modifiedAt = mod, source = "folder",
                )
            }
        }
        dirs.forEach { (id, name) -> walk(c, tree, id, "$path/$name", depth + 1, out, skipMedia) }
    }

    /** Download and Documents, read directly when "All files access" is on. Nothing outside these two folders. */
    private suspend fun listAllFiles(c: Context, dao: PhoneDao) {
        if (!hasAllFiles()) { sync(dao, "allfiles", emptyList()); return }
        val skipMedia = hasMedia(c)
        val out = mutableListOf<PhoneFile>()
        allFilesRoots().forEach { root ->
            root.walkTopDown().maxDepth(6)
                .onEnter { !it.name.startsWith(".") }
                .filter { it.isFile && !it.name.startsWith(".") }
                .take(8000)
                .forEach { f ->
                    val mime = android.webkit.MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
                    val kind = PhoneKinds.kindOf(mime, f.name)
                    if (skipMedia && kind != "doc") return@forEach
                    val parent = f.parentFile?.relativeTo(root.parentFile ?: root)?.path ?: root.name
                    out += PhoneFile(
                        uri = Uri.fromFile(f).toString(), kind = kind, name = f.name, folder = parent, mime = mime,
                        size = f.length(), takenAt = f.lastModified(), modifiedAt = f.lastModified(), source = "allfiles",
                    )
                }
        }
        sync(dao, "allfiles", out)
    }

    /** Files you picked one by one. Any that were deleted or lost their grant drop out. */
    private suspend fun listPicked(c: Context, dao: PhoneDao) {
        val out = mutableListOf<PhoneFile>()
        val gone = mutableListOf<String>()
        PhoneFolders.files(c).forEach { u ->
            val row = runCatching {
                c.contentResolver.query(u, null, null, null, null)?.use { cur ->
                    if (!cur.moveToFirst()) return@use null
                    fun str(col: String) = cur.getColumnIndex(col).takeIf { it >= 0 }?.let { cur.getString(it) }
                    fun long(col: String) = cur.getColumnIndex(col).takeIf { it >= 0 && !cur.isNull(it) }?.let { cur.getLong(it) }
                    val name = str(android.provider.OpenableColumns.DISPLAY_NAME).orEmpty()
                    val mime = c.contentResolver.getType(u).orEmpty()
                    val mod = long(DocumentsContract.Document.COLUMN_LAST_MODIFIED) ?: 0L
                    PhoneFile(
                        uri = u.toString(), kind = PhoneKinds.kindOf(mime, name), name = name, folder = "Picked files", mime = mime,
                        size = long(android.provider.OpenableColumns.SIZE) ?: 0L, takenAt = mod, modifiedAt = mod, source = "picked",
                    )
                }
            }.getOrNull()
            if (row != null) out += row else gone += u.toString()
        }
        if (gone.isNotEmpty()) PhoneFolders.forgetFiles(c, gone)
        sync(dao, "picked", out)
    }

    /** Adds what's new or changed (enrichment starts over for changed files), and forgets what's gone. */
    private suspend fun sync(dao: PhoneDao, source: String, seen: List<PhoneFile>) {
        val known = dao.stamps(source).associateBy { it.uri }
        val fresh = seen.filter { f -> known[f.uri].let { it == null || it.modifiedAt != f.modifiedAt || it.size != f.size } }
            .map { if (PhoneKinds.wantsText(it)) it else it.copy(textDone = true) }
            .map { if (it.kind == "photo" || it.kind == "video") it else it.copy(metaDone = true, signalsDone = true) }
            .map { if (it.kind == "photo" && !PhoneKinds.isScreenshot(it)) it else it.copy(labelsDone = true) }
        fresh.chunked(500).forEach { dao.upsert(it) }
        val now = seen.map { it.uri }.toHashSet()
        known.keys.filter { it !in now }.chunked(500).forEach { dao.delete(it) }
    }

    // ── Where, when, what it says, what it looks like ──────────────

    private suspend fun enrich(app: MindSpaceApp, dao: PhoneDao, budget: Int, onProgress: (String) -> Unit) {
        val placeCache = HashMap<String, String?>()
        dao.all().forEach { f -> if (f.place != null && f.lat != null && f.lng != null) placeCache[cell(f.lat, f.lng)] = f.place }

        var left = budget * 4 // cheap
        while (left > 0) {
            val batch = dao.needMeta(100).takeIf { it.isNotEmpty() } ?: break
            onProgress("reading where your photos were taken…")
            dao.upsert(batch.map { meta(app, it, placeCache) })
            left -= batch.size
        }
        left = budget * 2
        while (left > 0) {
            val batch = dao.needSignals(60).takeIf { it.isNotEmpty() } ?: break
            onProgress("looking for duplicates and blurry shots…")
            dao.upsert(batch.map { signals(app, it) })
            left -= batch.size
        }
        left = budget * 2
        while (left > 0) {
            val batch = dao.needLabels(40).takeIf { it.isNotEmpty() } ?: break
            onProgress("learning what's in your photos…")
            dao.upsert(batch.map { f -> f.copy(labels = runCatching { labels(app, f) }.getOrNull(), labelsDone = true) })
            left -= batch.size
        }
        left = budget
        while (left > 0) {
            val batch = dao.needText(20).takeIf { it.isNotEmpty() } ?: break
            onProgress("reading screenshots and documents…")
            dao.upsert(batch.map { f -> f.copy(text = runCatching { readText(app, f) }.getOrNull()?.take(2000), textDone = true) })
            left -= batch.size
        }
        onProgress("")
    }

    private fun cell(lat: Double, lng: Double) = String.format(Locale.US, "%.2f,%.2f", lat, lng)

    private fun meta(app: MindSpaceApp, f: PhoneFile, cache: HashMap<String, String?>): PhoneFile = runCatching {
        val uri = Uri.parse(f.uri)
        var lat: Double? = null
        var lng: Double? = null
        var taken: Long? = null
        if (f.kind == "photo") {
            app.contentResolver.openInputStream(MediaMeta.originalUri(app, uri))?.use { s ->
                val exif = ExifInterface(s)
                exif.latLong?.let { lat = it[0]; lng = it[1] }
                taken = exif.dateTimeOriginal ?: exif.dateTime
            }
        } else {
            val (tag, _) = MediaMeta.readVideo(app, uri)
            lat = tag?.lat; lng = tag?.lng; taken = tag?.takenAt
        }
        val la = lat; val ln = lng
        val place = if (la != null && ln != null && !(la == 0.0 && ln == 0.0)) {
            val key = cell(la, ln)
            if (cache.containsKey(key)) cache[key] else town(app, la, ln).also { cache[key] = it }
        } else null
        f.copy(lat = la, lng = ln, place = place, takenAt = taken?.takeIf { f.takenAt <= 0 } ?: f.takenAt, metaDone = true)
    }.getOrElse { f.copy(metaDone = true) }

    /** Town or area name ("Kodaikanal", "Jayanagar") for coordinates, from the phone's own geocoder. */
    @Suppress("DEPRECATION")
    private fun town(c: Context, lat: Double, lng: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        val a = Geocoder(c, Locale.ENGLISH).getFromLocation(lat, lng, 1)?.firstOrNull() ?: return null
        (a.locality ?: a.subAdminArea ?: a.adminArea)?.let { town ->
            a.subLocality?.takeIf { it != town }?.let { "$it, $town" } ?: town
        }
    }.getOrNull()

    private fun signals(c: Context, f: PhoneFile): PhoneFile {
        val bmp = thumbnail(c, Uri.parse(f.uri), 256) ?: return f.copy(signalsDone = true)
        return try {
            val (hash, sharp) = ImageSignals.of(bmp)
            f.copy(hash = hash, sharpness = sharp, signalsDone = true)
        } catch (e: Exception) {
            f.copy(signalsDone = true)
        } finally {
            bmp.recycle()
        }
    }

    private val labeler by lazy {
        com.google.mlkit.vision.label.ImageLabeling.getClient(
            com.google.mlkit.vision.label.defaults.ImageLabelerOptions.Builder().setConfidenceThreshold(0.62f).build()
        )
    }

    /** What's in a photo, on the phone: up to six labels like "beach, sky, people", lower case. */
    private suspend fun labels(c: Context, f: PhoneFile): String? {
        val bmp = thumbnail(c, Uri.parse(f.uri), 448) ?: return null
        return try {
            kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                labeler.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener { list -> if (cont.isActive) cont.resume(list.sortedByDescending { it.confidence }.take(6).joinToString(", ") { it.text.lowercase(Locale.ROOT) }.ifBlank { null }) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        } finally {
            bmp.recycle()
        }
    }

    fun thumbnail(c: Context, uri: Uri, px: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) c.contentResolver.loadThumbnail(uri, Size(px, px), null)
        else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }
    }.getOrNull()

    /** On the phone only: ML Kit reads pictures and PDF pages; plain text and Word files are read directly. */
    private suspend fun readText(app: MindSpaceApp, f: PhoneFile): String? {
        val uri = Uri.parse(f.uri)
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return when {
            f.kind == "photo" -> app.ocrProcessor.extractTextFromUri(uri).ifBlank { null }
            f.mime == "application/pdf" || ext == "pdf" -> pdfText(app, uri)
            f.mime.startsWith("text/") || ext in setOf("txt", "md", "csv", "json") ->
                app.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(20_000).toString(Charsets.UTF_8) }
            ext == "docx" -> docxText(app.contentResolver, uri)
            else -> null
        }
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) { val r = read(buf, read, n - read); if (r < 0) break; read += r }
        return buf.copyOf(read)
    }

    private suspend fun pdfText(app: MindSpaceApp, uri: Uri): String? {
        val pfd = app.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return pfd.use { fd ->
            PdfRenderer(fd).use { pdf ->
                (0 until minOf(pdf.pageCount, 3)).mapNotNull { i ->
                    pdf.openPage(i).use { page ->
                        val w = 1240
                        val h = (page.height * w / page.width.coerceAtLeast(1)).coerceIn(200, 2400)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val t = runCatching { app.ocrProcessor.extractTextFromBitmap(bmp) }.getOrNull()
                        bmp.recycle()
                        t?.ifBlank { null }
                    }
                }.joinToString("\n").ifBlank { null }
            }
        }
    }

    private fun docxText(r: ContentResolver, uri: Uri): String? = r.openInputStream(uri)?.use { s ->
        ZipInputStream(s).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == "word/document.xml" } ?: return null
            zip.readNBytesCompat(400_000).toString(Charsets.UTF_8)
                .replace(Regex("</w:p>"), "\n").replace(Regex("<[^>]+>"), "").replace(Regex("[ \t]+"), " ").trim().take(4000)
        }
    }

    // ── The phone's own bin (Android 11+) ──────────────────────────

    /** Photos and videos in the phone's 30-day bin, newest first. Gallery apps with their own bin keep it to themselves. */
    fun binned(c: Context): List<BinItem> {
        if (Build.VERSION.SDK_INT < 30 || !(hasMedia(c) || hasPartialMedia(c))) return emptyList()
        val out = mutableListOf<BinItem>()
        listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "photo", MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "video").forEach { (col, kind) ->
            val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
            val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_EXPIRES, MediaStore.MediaColumns.DATE_TAKEN)
            runCatching {
                c.contentResolver.query(col, proj, args, null)?.use { cur ->
                    while (cur.moveToNext()) {
                        out += BinItem(
                            uri = ContentUris.withAppendedId(col, cur.getLong(0)), kind = kind, name = cur.getString(1).orEmpty(),
                            size = cur.getLong(2), expiresAt = cur.getLong(3) * 1000, takenAt = cur.getLong(4)
                        )
                    }
                }
            }
        }
        return out.sortedByDescending { it.expiresAt }
    }

    data class BinItem(val uri: Uri, val kind: String, val name: String, val size: Long, val expiresAt: Long, val takenAt: Long)

    /** System prompt to move photos and videos to the bin ([toBin]) or bring them back. Android 11+. */
    fun binRequest(c: Context, uris: List<Uri>, toBin: Boolean): android.content.IntentSender? =
        if (Build.VERSION.SDK_INT >= 30 && uris.isNotEmpty())
            runCatching { MediaStore.createTrashRequest(c.contentResolver, uris, toBin).intentSender }.getOrNull()
        else null

    fun day(ms: Long): String = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(java.util.Date(ms))
}
