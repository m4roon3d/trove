package com.keepsakeai.app.songs

import com.keepsakeai.app.data.local.MemoryEntity
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** A song Gemini thinks it is. No lyrics are kept: only what identifies the song. */
data class Song(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val year: String = "",
    val language: String = "",
    val why: String = "",
) {
    /** "Kannalane — A. R. Rahman, K. S. Chithra" */
    val label get() = title + if (artist.isNotBlank()) " — $artist" else ""
}

/** The pure parts of song search: reading Gemini's answer, music links, and finding songs you've saved. */
object SongFind {
    const val COLLECTION = "Music"
    const val TAG = "song"

    /** Reads `[{...}]` or `{"matches": [...]}`, even with code fences or a line of prose around it. Best first, at most 3. */
    fun parse(text: String?): List<Song> {
        if (text.isNullOrBlank()) return emptyList()
        val t = text.replace("```json", "").replace("```", "").trim()
        val arr: JSONArray = runCatching {
            val a = t.indexOf('['); val o = t.indexOf('{')
            if (a >= 0 && (o < 0 || a < o)) JSONArray(t.substring(a, t.lastIndexOf(']') + 1))
            else JSONObject(t.substring(o, t.lastIndexOf('}') + 1)).optJSONArray("matches") ?: JSONArray()
        }.getOrElse { return emptyList() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            fun s(k: String) = o.optString(k).trim().takeUnless { it.equals("null", true) || it.equals("unknown", true) }.orEmpty()
            val title = s("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Song(title, s("artist"), s("album"), s("year").take(4), s("language"), s("why").take(140))
        }.distinctBy { norm(it.title) + "|" + norm(it.artist) }.take(3)
    }

    /** What Gemini heard in a recording ("female voice, Tamil, slow melody, words like…"), if it said. */
    fun heard(text: String?): String? = runCatching {
        val t = text.orEmpty().replace("```json", "").replace("```", "")
        JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1)).optString("heard").trim().takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Search links in the music apps people use in India; no accounts or keys needed. */
    fun links(song: Song): List<Pair<String, String>> {
        val q = listOf(song.title, song.artist.substringBefore(",")).filter { it.isNotBlank() }.joinToString(" ")
        return listOf(
            "Spotify" to "https://open.spotify.com/search/${enc(q).replace("+", "%20")}",
            "YouTube Music" to "https://music.youtube.com/search?q=${enc(q)}",
            "JioSaavn" to "https://www.jiosaavn.com/search/${enc(q).replace("+", "%20")}",
            "Apple Music" to "https://music.apple.com/in/search?term=${enc(q)}",
        )
    }

    /** Each service's Android app, so its own icon can be shown (from the phone, when it's installed). */
    val APPS = mapOf(
        "Spotify" to "com.spotify.music",
        "YouTube Music" to "com.google.android.apps.youtube.music",
        "JioSaavn" to "com.jio.media.jiobeats",
        "Apple Music" to "com.apple.android.music",
    )

    private val linkLine = Regex("""^\[([^\]]+)]\((https?://[^)\s]+)\)$""")

    /** The music links kept in a song card's text. */
    fun linksIn(raw: String): List<Pair<String, String>> =
        raw.lines().mapNotNull { l -> linkLine.find(l.trim())?.let { it.groupValues[1] to it.groupValues[2] } }.filter { it.first in APPS }

    /** A song card's text without its link lines (they're shown as buttons). */
    fun withoutLinks(raw: String): String =
        raw.lines().filterNot { l -> linkLine.find(l.trim())?.groupValues?.get(1) in APPS }.joinToString("\n").trimEnd()

    /** The card's text: who, what, where it's from, how you found it, and the links. */
    fun cardText(song: Song, via: String, heardAt: String?, shared: Pair<String, String>? = null): String = buildString {
        appendLine(song.label)
        val from = listOf(song.album, song.year, song.language).filter { it.isNotBlank() }.joinToString(" · ")
        if (from.isNotBlank()) appendLine(from)
        appendLine()
        appendLine("Found $via" + (heardAt?.let { ", $it" } ?: ""))
        shared?.let { (name, url) -> appendLine(if (name.startsWith("Open")) "[$name]($url)" else "[Open in $name]($url)") }
        appendLine()
        links(song).forEach { (name, url) -> appendLine("[$name]($url)") }
    }.trimEnd()

    fun summary(song: Song, via: String): String =
        listOf(song.artist.takeIf { it.isNotBlank() }?.let { "By $it" }, song.album.takeIf { it.isNotBlank() }?.let { "from $it" },
            song.year.takeIf { it.isNotBlank() }?.let { "($it)" }).filterNotNull().joinToString(" ").ifBlank { song.title } +
            ". Found $via."

    fun isSong(m: MemoryEntity) = m.collectionName.equals(COLLECTION, true) &&
        m.tagsCsv.split(",").any { it.trim().equals(TAG, true) }

    fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Your saved songs, matching every word you typed (title, artist, film, who sent it, where you heard it). Newest first. */
    fun own(memories: List<MemoryEntity>, query: String): List<MemoryEntity> {
        val words = norm(query).split(" ").filter { it.length >= 2 }
        return memories.filter { m ->
            val songish = isSong(m) || m.tagsCsv.split(",").any { it.trim().equals("to listen", true) }
            songish && norm("${m.title} ${m.aiSummary} ${m.rawContent} ${m.tagsCsv}").let { hay -> words.all { it in hay } }
        }.sortedByDescending { it.createdAt }
    }
}
