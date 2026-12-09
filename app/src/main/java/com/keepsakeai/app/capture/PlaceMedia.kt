package com.keepsakeai.app.capture

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Photos and videos for a shared place (a hotel, homestay, getaway, flat or any spot): the listing's own gallery,
 * its video tours, and if it has none, a few YouTube tours found by name. Photos are saved on the phone so the card
 * keeps them. Page reading is pure and unit-tested.
 */
object PlaceMedia {
    data class Video(val url: String, val thumb: String?, val title: String?)
    data class Found(val images: List<String>, val videos: List<Video>)

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).followRedirects(true).build()
    }

    private val placeHosts = listOf(
        "airbnb.", "booking.com", "agoda.", "makemytrip.", "goibibo.", "cleartrip.", "yatra.", "oyorooms.", "oyo.", "trivago.",
        "tripadvisor.", "expedia.", "hotels.com", "stayvista.", "saffronstays.", "lohono.", "vista-rooms", "zostel.", "hostelworld.",
        "treebo.", "fabhotels.", "ixigo.", "easemytrip.", "thrillophilia.", "holidify.", "99acres.", "magicbricks.", "housing.com",
        "nobroker.", "squareyards.", "commonfloor.", "makaan.", "proptiger.", "nestaway.", "zolo", "maps.app.goo.gl", "google.com/maps",
        "goo.gl/maps", "maps.google.", "tajhotels.", "marriott.", "hilton.", "hyatt.", "itchotels.", "oberoihotels.", "clubmahindra.", "sterlingholidays.",
    )
    private val placeWords = Regex(
        """\b(hotel|homestay|home ?stay|resort|villa|cottage|getaway|staycation|bnb|b&b|hostel|lodge|retreat|farm ?stay|glamping|camp(site)?|""" +
            """property|apartment|flat|\d ?bhk|plot|house for (rent|sale)|for rent|for sale|rental|pg\b|co-?living|cafe|restaurant|beach|waterfall|trek|viewpoint)\b""",
        RegexOption.IGNORE_CASE
    )
    private val mediaWords = Regex("""\b(photos?|pics?|pictures?|images?|videos?|media|gallery|tour)\b""", RegexOption.IGNORE_CASE)

    /** A link that's probably a place to stay, live or visit. */
    fun looksLikePlace(url: String?, text: String): Boolean {
        val u = url?.lowercase(Locale.ROOT).orEmpty()
        return placeHosts.any { it in u } || placeWords.containsMatchIn(text)
    }

    /** The note asks for photos or videos ("get me pics of this place"). */
    fun noteAsksForMedia(note: String) = mediaWords.containsMatchIn(note)

    // ── Reading a page ─────────────────────────────

    /** The photos and videos a listing page carries, best first. */
    fun parse(html: String, baseUrl: String): Found {
        val doc = Jsoup.parse(html, baseUrl)
        val images = LinkedHashSet<String>()
        val videos = LinkedHashMap<String, Video>()

        // What the page itself says is its picture.
        doc.select("meta[property=og:image], meta[property=og:image:secure_url], meta[property=og:image:url], meta[name=twitter:image], meta[name=twitter:image:src], meta[itemprop=image]")
            .forEach { add(images, it.absUrl("content").ifBlank { it.attr("content") }) }
        doc.select("link[rel=image_src]").forEach { add(images, it.absUrl("href")) }

        // Structured data: hotels, lodging, rentals and their galleries and video tours.
        doc.select("script[type=application/ld+json]").forEach { s ->
            runCatching {
                val raw = s.data().trim()
                val node: Any = if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw)
                walk(node, images, videos)
            }
        }

        // Videos on the page.
        doc.select("meta[property=og:video], meta[property=og:video:url], meta[property=og:video:secure_url]").forEach { m ->
            m.attr("content").takeIf { it.startsWith("http") }?.let { addVideo(videos, it, null, null) }
        }
        doc.select("iframe[src], iframe[data-src], a[href]").forEach { e ->
            val link = e.absUrl("src").ifBlank { e.absUrl("data-src") }.ifBlank { e.absUrl("href") }
            youtubeId(link)?.let { addVideo(videos, "https://www.youtube.com/watch?v=$it", null, e.attr("title").ifBlank { null }) }
        }
        doc.select("video[src], video source[src]").forEach { v ->
            v.absUrl("src").takeIf { it.isNotBlank() }?.let { addVideo(videos, it, v.closest("video")?.absUrl("poster")?.ifBlank { null }, null) }
        }

        // The gallery itself: big pictures, not logos and icons.
        if (images.size < 10) {
            doc.select("img").forEach { img ->
                val w = img.attr("width").toIntOrNull()
                if (w != null && w < 300) return@forEach
                val src = listOf("data-src", "data-lazy-src", "data-original", "src").map { img.absUrl(it) }.firstOrNull { it.startsWith("http") }
                    ?: img.attr("srcset").split(",").lastOrNull()?.trim()?.substringBefore(" ")?.let { abs(doc, it) }
                if (src != null && looksLikePhoto(src)) add(images, src)
            }
        }
        val distinct = images.distinctBy { key(it) }
        return Found(distinct.take(12), videos.values.take(4))
    }

    private fun walk(node: Any?, images: MutableSet<String>, videos: MutableMap<String, Video>) {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), images, videos)
            is JSONObject -> {
                val type = node.opt("@type").toString().lowercase(Locale.ROOT)
                if ("videoobject" in type) {
                    val url = node.optString("contentUrl").ifBlank { node.optString("embedUrl") }.ifBlank { node.optString("url") }
                    val thumb = node.opt("thumbnailUrl").let { if (it is JSONArray) it.optString(0) else it?.toString() }
                    if (url.startsWith("http")) addVideo(videos, youtubeId(url)?.let { "https://www.youtube.com/watch?v=$it" } ?: url, thumb?.takeIf { it.startsWith("http") }, node.optString("name").ifBlank { null })
                }
                when (val img = node.opt("image") ?: node.opt("photo")) {
                    is String -> add(images, img)
                    is JSONArray -> for (i in 0 until img.length()) when (val x = img.opt(i)) {
                        is String -> add(images, x)
                        is JSONObject -> add(images, x.optString("contentUrl").ifBlank { x.optString("url") })
                    }
                    is JSONObject -> add(images, img.optString("contentUrl").ifBlank { img.optString("url") })
                }
                node.keys().forEach { k -> if (k != "image" && k != "photo") node.opt(k).let { if (it is JSONObject || it is JSONArray) walk(it, images, videos) } }
            }
        }
    }

    private fun add(set: MutableSet<String>, url: String?) {
        val u = url?.trim().orEmpty()
        if (u.startsWith("http") && looksLikePhoto(u, lenient = true)) set += u
    }

    private fun addVideo(map: MutableMap<String, Video>, url: String, thumb: String?, title: String?) {
        val id = youtubeId(url)
        val key = id ?: url
        if (key in map) return
        map[key] = Video(url, thumb ?: id?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }, title)
    }

    private fun abs(doc: Document, u: String): String? = runCatching { URI(doc.location()).resolve(u).toString() }.getOrNull()

    private val notPhoto = Regex("""logo|icon|sprite|avatar|favicon|placeholder|blank\.|pixel|badge|flag|emoji|spinner|loader|\.svg|\.gif|1x1|tracking|/ads?/""", RegexOption.IGNORE_CASE)
    private val photoExt = Regex("""\.(jpe?g|webp|png|avif)(\?|$)|/images?/|/photos?/|/media/|/im/pictures/|bstatic\.com/xdata/images/hotel|imgcy|ytimg""", RegexOption.IGNORE_CASE)

    fun looksLikePhoto(url: String, lenient: Boolean = false): Boolean =
        !notPhoto.containsMatchIn(url) && (lenient || photoExt.containsMatchIn(url))

    /** The same picture in another size counts once. */
    private fun key(url: String) = url.substringBefore("?").lowercase(Locale.ROOT)
        .replace(Regex("""/(max|square|w|h)\d+(x\d+)?/"""), "/").replace(Regex("""[-_]\d{2,4}x\d{2,4}"""), "")

    private val ytId = Regex("""(?:youtube\.com/(?:watch\?(?:.*&)?v=|embed/|shorts/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})""")
    fun youtubeId(url: String): String? = ytId.find(url)?.groupValues?.get(1)

    /** YouTube's search results page lists video ids and titles; a few tours of a place by name. */
    fun parseYoutubeResults(html: String, max: Int = 3): List<Video> {
        val out = LinkedHashMap<String, Video>()
        Regex(""""videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})".{0,1500}?"title":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)"""").findAll(html).forEach { m ->
            val id = m.groupValues[1]
            if (id !in out && out.size < max) {
                val title = runCatching { JSONObject("{\"t\":\"${m.groupValues[2]}\"}").getString("t") }.getOrDefault(m.groupValues[2])
                out[id] = Video("https://www.youtube.com/watch?v=$id", "https://i.ytimg.com/vi/$id/hqdefault.jpg", title)
            }
        }
        return out.values.toList()
    }

    // ── On the phone ─────────────────────────────

    /** Reads the page and, if it has no videos, looks for tours by [name]. */
    suspend fun find(url: String?, name: String): Found = withContext(Dispatchers.IO) {
        val page = url?.let { u ->
            runCatching {
                client.newCall(Request.Builder().url(u).header("User-Agent", UA).header("Accept-Language", "en-IN,en;q=0.9").build()).execute().use { r ->
                    if (!r.isSuccessful) null else parse(r.body?.string().orEmpty(), r.request.url.toString())
                }
            }.getOrNull()
        } ?: Found(emptyList(), emptyList())
        val videos = page.videos.ifEmpty {
            if (name.isBlank()) emptyList() else runCatching {
                val q = URLEncoder.encode("$name tour", "UTF-8")
                client.newCall(Request.Builder().url("https://www.youtube.com/results?search_query=$q").header("User-Agent", UA).header("Accept-Language", "en").build())
                    .execute().use { r -> if (r.isSuccessful) parseYoutubeResults(r.body?.string().orEmpty()) else emptyList() }
            }.getOrDefault(emptyList())
        }
        Found(page.images, videos)
    }

    /** Saves up to [max] real photos (not thumbnails) on the phone; returns their file uris. */
    suspend fun download(context: Context, images: List<String>, memoryId: Long, max: Int = 8): List<String> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "place_media").apply { mkdirs() }
        val out = mutableListOf<String>()
        for ((i, url) in images.withIndex()) {
            if (out.size >= max) break
            runCatching {
                client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
                    val type = r.header("Content-Type").orEmpty()
                    if (!r.isSuccessful || (type.isNotBlank() && !type.startsWith("image/"))) return@use
                    val bytes = r.body?.bytes() ?: return@use
                    if (bytes.size < 12_000) return@use
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    if (o.outWidth < 400 || o.outHeight < 250) return@use
                    val f = File(dir, "m${memoryId}_$i.img").apply { writeBytes(bytes) }
                    out += Uri.fromFile(f).toString()
                }
            }
        }
        out
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("place_videos", Context.MODE_PRIVATE)

    fun saveVideos(c: Context, memoryId: Long, videos: List<Video>) {
        val arr = JSONArray()
        videos.forEach { arr.put(JSONObject().put("url", it.url).put("thumb", it.thumb ?: "").put("title", it.title ?: "")) }
        prefs(c).edit().putString(memoryId.toString(), arr.toString()).apply()
    }

    fun videos(c: Context, memoryId: Long): List<Video> = runCatching {
        val arr = JSONArray(prefs(c).getString(memoryId.toString(), "[]"))
        List(arr.length()) { i -> arr.getJSONObject(i).let { Video(it.getString("url"), it.optString("thumb").ifBlank { null }, it.optString("title").ifBlank { null }) } }
    }.getOrDefault(emptyList())
}
