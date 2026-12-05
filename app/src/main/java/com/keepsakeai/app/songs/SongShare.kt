package com.keepsakeai.app.songs

import com.keepsakeai.app.MindSpaceApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * A song shared into trove from Shazam, Spotify, YouTube Music, JioSaavn, Apple Music, Gaana or Wynk becomes the same
 * song card trove's own song search makes: cover, music buttons, a listen intent. The shared link is kept on the card.
 */
object SongShare {
    /** What a share tells us before any lookup. */
    data class Shared(val service: String, val url: String?, val title: String? = null, val artist: String? = null, val trackId: String? = null)

    private val url = Regex("""https?://\S+""")
    private val shazamText = Regex("""(?i)discover(?:ed)?\s+(.+?)\s+by\s+(.+?)(?:\s+on\s+shazam)?[.!]?\s*(?:https?://|$)""")

    private fun service(u: String): String? {
        val h = runCatching { java.net.URI(u).host?.lowercase()?.removePrefix("www.") }.getOrNull() ?: return null
        return when {
            h.endsWith("shazam.com") || h == "shz.am" -> "Shazam"
            h == "open.spotify.com" || h == "spotify.link" -> "Spotify"
            h == "music.youtube.com" -> "YouTube Music"
            h.endsWith("jiosaavn.com") -> "JioSaavn"
            h == "music.apple.com" -> "Apple Music"
            h == "gaana.com" -> "Gaana"
            h == "wynk.in" -> "Wynk"
            else -> null
        }
    }

    /** Is this share a song? Only track links count (a Spotify playlist or a JioSaavn album isn't one song). */
    fun detect(text: String): Shared? {
        val link = url.find(text)?.value?.trimEnd('.', ',', ')')
        val svc = link?.let(::service) ?: if (text.contains("shazam", true)) "Shazam" else return null
        val path = runCatching { java.net.URI(link ?: "").path.orEmpty() }.getOrDefault("")
        val query = runCatching { java.net.URI(link ?: "").query.orEmpty() }.getOrDefault("")
        fun slug(seg: String): String? = path.split("/").let { p -> p.indexOf(seg).takeIf { it >= 0 }?.let { p.getOrNull(it + 1) } }
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }?.replace('-', ' ')?.replace('_', ' ')?.trim()?.takeIf { it.isNotBlank() }
        return when (svc) {
            "Shazam" -> shazamText.find(text)?.let { Shared(svc, link, it.groupValues[1].trim().trim('"', '“', '”'), it.groupValues[2].trim()) }
                ?: link?.takeIf { "/track/" in path || "/song/" in path }?.let {
                    // shazam.com/track/<id>/<name-slug>: the name is the last part; a bare id leaves the lookup to the link.
                    val last = path.trimEnd('/').substringAfterLast('/').replace('-', ' ').trim()
                    Shared(svc, it, last.takeIf { n -> n.isNotBlank() && !n.all(Char::isDigit) })
                }
            "Spotify" -> if ("/track/" in path || link!!.contains("spotify.link")) Shared(svc, link, titleBeforeLink(text)) else null
            "YouTube Music" -> if (path.startsWith("/watch")) Shared(svc, link, titleBeforeLink(text)) else null
            "JioSaavn" -> slug("song")?.let { Shared(svc, link, it) }
            "Apple Music" -> Regex("""(?:^|&)i=(\d+)""").find(query)?.let { Shared(svc, link, titleBeforeLink(text), trackId = it.groupValues[1]) }
                ?: if ("/song/" in path) Shared(svc, link, slug("song"), trackId = path.trimEnd('/').substringAfterLast('/').takeIf { it.all(Char::isDigit) }) else null
            "Gaana" -> slug("song")?.let { Shared(svc, link, it) }
            "Wynk" -> slug("song")?.let { Shared(svc, link, it) }
            else -> null
        }
    }

    /** Text people's apps put before the link: "Kannalane · A.R. Rahman", "Listen to Tum Hi Ho by Arijit Singh on …". */
    private fun titleBeforeLink(text: String): String? = text.substringBefore("http").trim()
        .removePrefix("Listen to").removePrefix("Check out").removeSuffix(":").trim()
        .replace(Regex("""(?i)\s+on (Spotify|YouTube Music|Apple Music)\.?$"""), "").trim()
        .takeIf { it.length in 2..140 }

    /** "Title · Artist", "Title - Artist", "Title by Artist" → (title, artist). */
    fun split(s: String): Pair<String, String> {
        Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE).find(s)?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
        listOf(" · ", " - ", " – ", " — ").forEach { sep -> if (sep in s) return s.substringBefore(sep).trim() to s.substringAfter(sep).trim() }
        return s.trim() to ""
    }

    private val client by lazy { OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build() }

    private fun get(u: String): String? = runCatching {
        client.newCall(Request.Builder().url(u).header("User-Agent", com.keepsakeai.app.cover.CoverPhotos.USER_AGENT).build()).execute()
            .use { r -> if (r.isSuccessful) r.body?.string() else null }
    }.getOrNull()

    /** Ask the service itself what the song is (free, no key): Apple's lookup by track id, or Spotify's / YouTube's oEmbed title. */
    private fun fromService(s: Shared): Song? = when {
        s.service == "Apple Music" && s.trackId != null ->
            get("https://itunes.apple.com/lookup?country=IN&id=${s.trackId}")?.let { j ->
                JSONObject(j).optJSONArray("results")?.optJSONObject(0)?.let { r ->
                    Song(r.optString("trackName"), r.optString("artistName"), r.optString("collectionName").replace(Regex("""\s*\(Original Motion Picture Soundtrack\)"""), ""),
                        r.optString("releaseDate").take(4)).takeIf { it.title.isNotBlank() }
                }
            }
        (s.service == "Spotify" || s.service == "YouTube Music") && s.url != null -> {
            val endpoint = if (s.service == "Spotify") "https://open.spotify.com/oembed?url=" else "https://www.youtube.com/oembed?format=json&url="
            get(endpoint + URLEncoder.encode(s.url.replace("music.youtube.com", "www.youtube.com"), "UTF-8"))?.let { j ->
                val o = JSONObject(j)
                val title = o.optString("title").replace(Regex("""(?i)\s*[(\[](official|lyric|audio|video|full).*?[)\]]"""), "").trim()
                val author = o.optString("author_name").removeSuffix(" - Topic").trim()
                if (title.isBlank()) null else split(title).let { (t, a) -> Song(t, a.ifBlank { author }) }
            }
        }
        else -> null
    }

    /**
     * The full song: what the share or the service says, filled in by Gemini (film, year, language, the proper spelling).
     * Null when the share named nothing trove could look up, and the normal capture takes over.
     */
    suspend fun resolve(app: MindSpaceApp, s: Shared): Song? = withContext(Dispatchers.IO) {
        val base = fromService(s) ?: s.title?.let { t -> if (s.artist != null) Song(t, s.artist) else split(t).let { (a, b) -> Song(a, b) } }
        val ask = when {
            base != null -> listOf(base.title, base.artist.takeIf { it.isNotBlank() }?.let { "by $it" }).filterNotNull().joinToString(" ")
            s.url != null -> "the song at this ${s.service} link: ${s.url}"
            else -> return@withContext null
        }
        val (raw, _) = runCatching { app.mindPilotClient.findSongByWordsOrError(ask) }.getOrDefault(null to null)
        val guesses = SongFind.parse(raw)
        val best = if (base == null) guesses.firstOrNull() else guesses.firstOrNull { sameSong(it, base) }
        when {
            best != null && base != null -> best.copy(artist = best.artist.ifBlank { base.artist })
            best != null -> best
            else -> base
        }
    }

    private val songCue = Regex("""(?i)\b(song|songs|lyrics?|singer|sung by|music video|audio song|video song|full song|mp3|ost|soundtrack|track)\b""")

    /** A Google search that's clearly for a song ("kannalane song lyrics") → what's left once the cue words go; else null. */
    fun songQuery(q: String): String? {
        if (!songCue.containsMatchIn(q)) return null
        return q.replace(songCue, " ").replace(Regex("""\s+"""), " ").trim(' ', '-', '|').takeIf { it.length >= 2 }
    }

    /** A plain search ("pyaar yeh jaane kaisa hai") is a song search only if Gemini's best match is exactly what was searched. */
    fun searchIsSong(q: String, top: Song): Boolean {
        val nq = SongFind.norm(q); val nt = SongFind.norm(top.title)
        return nt.isNotBlank() && (nq == nt || (nt.split(" ").size >= 2 && nq.startsWith("$nt ")) || (nt.split(" ").size >= 3 && nt in nq))
    }

    private val musicWords = Regex("""(?i)\b(song|songs|lyrics?|singer|sung|music|album|soundtrack|ost|track|melody|playback)\b""")

    /** Does a saved share read like it's about a song (from its own words or the AI's title, summary and tags)? */
    fun aboutMusic(vararg texts: String): Boolean = texts.any { musicWords.containsMatchIn(it) }

    /** Gemini's pick is the song this share is about only if its title appears in what was shared or summarised. */
    fun mentioned(song: Song, vararg texts: String): Boolean {
        val t = SongFind.norm(song.title)
        if (t.length < 3) return false
        return texts.any { SongFind.norm(it).contains(t) }
    }

    /**
     * Last resort for any share (Google, Instagram, WhatsApp, a blog…): if what was saved is about one song, find that song.
     * Null when it isn't clearly one song, and the card stays as it is.
     */
    suspend fun fromCapture(app: MindSpaceApp, text: String, title: String, summary: String, tags: String): Song? {
        if (!aboutMusic(text, title, summary, tags)) return null
        val (raw, _) = runCatching { app.mindPilotClient.findSongByWordsOrError("$title. $summary. ${text.take(300)}") }.getOrDefault(null to null)
        // The song must be named in what was shared itself (not only in a linked article), so a news story about a
        // song stays an article.
        val said = text.replace(url, " ")
        return SongFind.parse(raw).firstOrNull { mentioned(it, said) }
    }

    /** Gemini's answer is this song if the titles share most of their words. */
    fun sameSong(a: Song, b: Song): Boolean {
        val x = SongFind.norm(a.title).split(" ").filter { it.length >= 2 }.toSet()
        val y = SongFind.norm(b.title).split(" ").filter { it.length >= 2 }.toSet()
        if (x.isEmpty() || y.isEmpty()) return false
        return (x intersect y).size * 2 >= minOf(x.size, y.size) + 1 || SongFind.norm(a.title) == SongFind.norm(b.title)
    }

}
