package com.keepsakeai.app.songs

import android.content.Context
import com.keepsakeai.app.data.local.MemoryEntity
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** A playlist worth trying, on one of the music services. */
data class Playlist(val service: String, val name: String, val url: String, val why: String = "", val isNew: Boolean = false, val cluster: String = "")

/**
 * Once a day: playlists that fit the songs you've saved, from Spotify, YouTube Music, JioSaavn and Apple Music,
 * leaning to good and recent ones and not repeating what it showed before.
 */
object PlaylistPicks {
    private const val PREFS = "playlist_picks"
    const val MIN_SONGS = 2

    private val hosts = mapOf(
        "Spotify" to listOf("open.spotify.com"),
        "YouTube Music" to listOf("music.youtube.com", "www.youtube.com", "youtube.com"),
        "JioSaavn" to listOf("www.jiosaavn.com", "jiosaavn.com"),
        "Apple Music" to listOf("music.apple.com"),
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** A search for the playlist on its service: used when the AI's link isn't a real link to that service. */
    fun searchUrl(service: String, name: String): String = when (service) {
        "Spotify" -> "https://open.spotify.com/search/${enc(name).replace("+", "%20")}/playlists"
        "YouTube Music" -> "https://music.youtube.com/search?q=${enc(name)}"
        "JioSaavn" -> "https://www.jiosaavn.com/search/playlist/${enc(name).replace("+", "%20")}"
        else -> "https://music.apple.com/in/search?term=${enc(name)}"
    }

    /** Which service a name refers to ("spotify", "YT Music", "Saavn"…), or null for anything else. */
    fun service(raw: String): String? {
        val s = raw.lowercase()
        return when {
            "spotify" in s -> "Spotify"
            "youtube" in s || "yt" in s -> "YouTube Music"
            "saavn" in s -> "JioSaavn"
            "apple" in s -> "Apple Music"
            else -> null
        }
    }

    /** Only keeps a link that really points at that service's site; otherwise searches the service for the playlist by name. */
    fun safeUrl(service: String, name: String, url: String?): String {
        val host = runCatching { java.net.URI(url ?: "").host?.lowercase() }.getOrNull()
        val ok = url != null && url.startsWith("https://") && host != null && hosts[service].orEmpty().any { host == it }
        return if (ok) url!! else searchUrl(service, name)
    }

    /** Reads Gemini's answer; drops ones already shown ([seen]); at most [max], spread across your song groups and services. */
    fun parse(text: String?, seen: Set<String>, max: Int = 8): List<Playlist> {
        if (text.isNullOrBlank()) return emptyList()
        val t = text.replace("```json", "").replace("```", "")
        val arr = runCatching { JSONArray(t.substring(t.indexOf('['), t.lastIndexOf(']') + 1)) }.getOrElse { return emptyList() }
        val all = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val svc = service(o.optString("service")) ?: return@mapNotNull null
            val name = o.optString("name").trim().takeIf { it.isNotBlank() && !it.equals("null", true) } ?: return@mapNotNull null
            val cluster = o.optString("cluster").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }.orEmpty().take(40)
            Playlist(svc, name.take(80), safeUrl(svc, name, o.optString("url").trim()), o.optString("why").trim().take(140), o.optBoolean("new", false), cluster)
        }.distinctBy { key(it) }.filterNot { key(it) in seen }
        // Round-robin across song groups, and within each group across services, so no group or service takes every slot.
        val groups = all.groupBy { it.cluster.lowercase() }.values.map { g ->
            val bySvc = g.groupBy { it.service }.values.map { it.toMutableList() }
            val mixed = mutableListOf<Playlist>()
            while (bySvc.any { it.isNotEmpty() }) bySvc.forEach { l -> if (l.isNotEmpty()) mixed += l.removeAt(0) }
            (if (g.first().cluster.isBlank()) mixed else mixed.take(MAX_PER_GROUP)).toMutableList()
        }
        val out = mutableListOf<Playlist>()
        while (out.size < max && groups.any { it.isNotEmpty() }) groups.forEach { l -> if (l.isNotEmpty() && out.size < max) out += l.removeAt(0) }
        // Shown grouped, in the order the groups first appear.
        val order = out.map { it.cluster.lowercase() }.distinct()
        return out.sortedBy { order.indexOf(it.cluster.lowercase()) }
    }

    const val MAX_PER_GROUP = 2

    /** Picks grouped for display: (group name, playlists), in order. Ungrouped ones come under "". */
    fun grouped(picks: List<Playlist>): List<Pair<String, List<Playlist>>> =
        picks.groupBy { it.cluster.lowercase() }.values.map { it.first().cluster to it }

    fun key(p: Playlist) = p.service + "|" + SongFind.norm(p.name)

    /** What the AI is told about your taste: your saved songs, newest first. */
    fun tasteLines(songs: List<MemoryEntity>, max: Int = 80): List<String> =
        songs.filter { SongFind.isSong(it) }.sortedByDescending { it.createdAt }.take(max).map { m ->
            val from = m.rawContent.lines().getOrNull(1)?.takeIf { "·" in it }.orEmpty()
            (m.title + if (from.isNotBlank()) " ($from)" else "").take(140)
        }

    // ── Kept on the phone ──

    fun save(context: Context, picks: List<Playlist>) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = (seen(context).toList() + picks.map(::key)).takeLast(300)
        p.edit()
            .putString("picks", JSONArray(picks.map { JSONObject().put("service", it.service).put("name", it.name).put("url", it.url).put("why", it.why).put("new", it.isNew).put("cluster", it.cluster) }).toString())
            .putLong("at", System.currentTimeMillis())
            .putString("seen", JSONArray(seen).toString())
            .apply()
    }

    fun picks(context: Context): List<Playlist> = runCatching {
        val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("picks", "[]"))
        (0 until arr.length()).map { i -> arr.getJSONObject(i).let { Playlist(it.getString("service"), it.getString("name"), it.getString("url"), it.optString("why"), it.optBoolean("new"), it.optString("cluster")) } }
    }.getOrDefault(emptyList())

    fun at(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("at", 0L)

    fun seen(context: Context): Set<String> = runCatching {
        val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("seen", "[]"))
        (0 until arr.length()).map { arr.getString(it) }.toSet()
    }.getOrDefault(emptySet())
}
