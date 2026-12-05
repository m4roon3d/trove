package com.keepsakeai.app.capture

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ExtractedLinkContent(
    val url: String,
    val title: String,
    val bodyText: String,
    val platform: String
)

/**
 * Fetches full article text (Long-doc Capture) or YouTube/TikTok metadata + descriptions
 * when the user shares a link into trove.
 */
object LinkContentExtractor {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

    fun extractFirstUrl(text: String): String? = urlRegex.find(text)?.value?.trimEnd('.', ',', ')')

    /** Google's short links for shared searches and pages (share.google, search.app, g.co, goo.gl), not Maps. */
    fun isGoogleShortLink(url: String): Boolean {
        val h = host(url) ?: return false
        return h == "share.google" || h == "search.app" || h == "g.co" || (h == "goo.gl" && !url.contains("/maps"))
    }

    private fun host(url: String) = runCatching { java.net.URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull()

    /** The query of a Google search link (google.com/search?q=…, any Google country site), or null. */
    fun googleQuery(url: String): String? {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val h = u.host?.lowercase()?.removePrefix("www.") ?: return null
        if (!h.matches(Regex("""google\.[a-z.]+""")) || u.path != "/search") return null
        return u.rawQuery.orEmpty().split("&").firstOrNull { it.startsWith("q=") }?.removePrefix("q=")
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.trim()?.takeIf { it.isNotBlank() }
    }

    private val noRedirects by lazy { client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    /**
     * Where a Google short link really goes. Follows the redirects one at a time (Google's own "you're being redirected"
     * page is read for its link too), so the search or page behind it is saved, not the redirect page.
     */
    fun resolveShortLink(url: String): String? = runCatching {
        var current = url
        repeat(6) {
            val req = Request.Builder().url(current).header("User-Agent", "Mozilla/5.0 (Linux; Android 15) trove/1.0").build()
            val next = noRedirects.newCall(req).execute().use { r ->
                r.header("Location")?.let { loc -> java.net.URI(current).resolve(loc).toString() }
                    ?: if (r.isSuccessful && host(current)?.let { it == "share.google" || it == "search.app" || it.startsWith("google.") } == true) {
                        val html = r.body?.string().orEmpty()
                        Regex("""(?i)(?:url=|href=")((?:https?://[^"'\s>]+)?/search\?[^"'\s>]+)""").find(html)?.groupValues?.get(1)
                            ?.replace("&amp;", "&")?.let { java.net.URI(current).resolve(it).toString() }
                    } else null
            } ?: return@runCatching current
            if (next == current) return@runCatching current
            current = next
            if (googleQuery(current) != null) return@runCatching current
        }
        current
    }.getOrNull()

    suspend fun fetch(url: String): ExtractedLinkContent? = withContext(Dispatchers.IO) {
        // A shared Google search: keep what was searched for, not Google's results page (which can't be read).
        val target = if (isGoogleShortLink(url)) resolveShortLink(url) ?: url else url
        googleQuery(target)?.let { q ->
            return@withContext ExtractedLinkContent(target, "Google search: $q", "Searched Google for \"$q\".", "Google search")
        }
        if (target != url) return@withContext fetch(target)
        val lower = url.lowercase()
        when {
            "youtube.com" in lower || "youtu.be" in lower -> fetchYouTubeOEmbed(url)
            "tiktok.com" in lower -> fetchTikTokOEmbed(url)
            else -> fetchArticleWithJsoup(url)
        }
    }

    private fun fetchYouTubeOEmbed(url: String): ExtractedLinkContent? {
        return runCatching {
            val encoded = URLEncoder.encode(url, "UTF-8")
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?url=$encoded&format=json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val title = json.optString("title", "YouTube Video")
                val author = json.optString("author_name", "Creator")
                ExtractedLinkContent(
                    url = url,
                    title = title,
                    bodyText = "YouTube video by $author: $title ($url)",
                    platform = "YouTube"
                )
            }
        }.getOrNull()
    }

    private fun fetchTikTokOEmbed(url: String): ExtractedLinkContent? {
        return runCatching {
            val encoded = URLEncoder.encode(url, "UTF-8")
            val req = Request.Builder()
                .url("https://www.tiktok.com/oembed?url=$encoded")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val title = json.optString("title", "TikTok Video")
                val author = json.optString("author_name", "Creator")
                ExtractedLinkContent(
                    url = url,
                    title = title.take(60),
                    bodyText = "TikTok by $author: $title ($url)",
                    platform = "TikTok"
                )
            }
        }.getOrNull()
    }

    private fun fetchArticleWithJsoup(url: String): ExtractedLinkContent? {
        return runCatching {
            val doc = Jsoup.connect(url)
                .userAgent("Mozilla/5.0 (Linux; Android 15) trove/1.0")
                .timeout(15000)
                .get()
            val title = doc.title().ifBlank { url }
            val paragraphs = doc.select("article p, main p, p")
                .map { it.text().trim() }
                .filter { it.length > 35 }
                .take(25)
                .joinToString("\\n\\n")
            val body = paragraphs.ifBlank { doc.body()?.text()?.take(3500).orEmpty() }
            ExtractedLinkContent(
                url = url,
                title = title,
                bodyText = body.take(4500),
                platform = "Article"
            )
        }.getOrNull()
    }
}
