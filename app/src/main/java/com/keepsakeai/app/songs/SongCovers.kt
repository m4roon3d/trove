package com.keepsakeai.app.songs

import android.content.Context
import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.data.local.MemoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Album art for a song: Apple's free iTunes Search (no key; artwork of the album or film soundtrack), else the film's
 * or album's Wikipedia photo. Cached on the phone; "" means nothing was found, so drawn art is used and it isn't asked again.
 */
object SongCovers {
    private val client by lazy { OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build() }
    private val memo = HashMap<String, String>()
    private const val PREFS = "song_covers"

    fun itunesUrl(song: Song): String {
        val q = listOf(song.title, song.artist.split(",", "&", ";", " and ").firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
        return "https://itunes.apple.com/search?media=music&entity=song&country=IN&limit=8&term=${URLEncoder.encode(q, "UTF-8")}"
    }

    private fun words(s: String) = SongFind.norm(s).split(" ").filter { it.length >= 3 }.toSet()

    /** The artwork of the result that is this song: the title's words match, and so does the artist or the film/album. */
    fun pickItunes(json: String, song: Song): String? {
        val results = JSONObject(json).optJSONArray("results") ?: return null
        val title = words(song.title)
        if (title.isEmpty()) return null
        val others = words(song.artist) + words(song.album)
        return (0 until results.length()).map { results.getJSONObject(it) }.firstOrNull { r ->
            val t = words(r.optString("trackName"))
            val titleOk = (title intersect t).size * 2 >= title.size
            val otherOk = others.isEmpty() || (others intersect (words(r.optString("artistName")) + words(r.optString("collectionName")))).isNotEmpty()
            titleOk && otherOk
        }?.optString("artworkUrl100")?.takeIf { it.startsWith("https://") }?.let(::bigger)
    }

    /** iTunes gives 100×100; the same image comes at 600×600 by asking for it in the name. */
    fun bigger(url: String) = url.replace(Regex("""/\d+x\d+(bb)?\.(jpg|png|webp)$"""), "/600x600bb.jpg")

    suspend fun coverFor(context: Context, song: Song): String? = withContext(Dispatchers.IO) {
        val key = SongFind.norm(song.title + "|" + song.artist)
        memo[key]?.let { return@withContext it.ifBlank { null } }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(key, null)?.let { memo[key] = it; return@withContext it.ifBlank { null } }
        var networkOk = true
        val itunes = runCatching {
            client.newCall(Request.Builder().url(itunesUrl(song)).build()).execute().use { r ->
                if (r.isSuccessful) pickItunes(r.body?.string().orEmpty(), song) else { networkOk = false; null }
            }
        }.onFailure { networkOk = false }.getOrNull()
        val found = itunes ?: song.album.takeIf { it.isNotBlank() }?.let { album ->
            // The film's (or album's) page; the year and "film" only narrow the search, the page must still name the album.
            CoverPhotos.photoFor(context, album, if (song.year.isNotBlank()) "${song.year} film" else "")
        }
        if (found == null && !networkOk) return@withContext null // try again next time
        memo[key] = found.orEmpty()
        prefs.edit().putString(key, found.orEmpty()).apply()
        found
    }

    /** The song a saved card is about: "Title — Artist" and the "Album · year · language" line under it. */
    fun songOf(m: MemoryEntity): Song? {
        if (!SongFind.isSong(m)) return null
        val first = m.rawContent.lineSequence().firstOrNull().orEmpty().ifBlank { m.title }
        val title = first.substringBefore(" — ").trim()
        val artist = first.substringAfter(" — ", "").trim()
        val parts = m.rawContent.lines().getOrNull(1)?.takeIf { "·" in it || it.isNotBlank() && !it.startsWith("Found") }
            ?.split("·")?.map { it.trim() }.orEmpty()
        val year = parts.firstOrNull { it.matches(Regex("\\d{4}")) }.orEmpty()
        val album = parts.firstOrNull { it.isNotBlank() && it != year }.orEmpty()
        val lang = parts.lastOrNull { it.isNotBlank() && it != year && it != album }.orEmpty()
        return Song(title, artist, album, year, lang)
    }
}
