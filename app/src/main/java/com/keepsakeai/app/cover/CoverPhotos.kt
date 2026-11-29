package com.keepsakeai.app.cover

import android.content.Context
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.explore.Explorations
import com.keepsakeai.app.intents.IntentActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Free cover photos for trip and place cards, from Wikipedia (no key, no cost).
 * Your own photo always wins; this is only for cards without one.
 */
object CoverPhotos {
    private val client by lazy { OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build() }
    private val memo = HashMap<String, String>()
    private const val PREFS = "cover_photos_v2"

    /** Wikimedia refuses image and API requests from apps that don't say who they are. */
    const val USER_AGENT = "trove/1.0 (personal Android app; https://github.com/m4roon3d/trove)"

    /** What to look up: the trip's destination or the place you want to try. Null for other cards. */
    fun subject(m: MemoryEntity): String? {
        val items = Explorations.split(m.rawContent).second
        val labels = listOf(IntentActions.TRIP_PLAN, IntentActions.ON_MAPS)
        return items.firstNotNullOfOrNull { item ->
            labels.firstOrNull { item.question.startsWith("$it: ") }?.let { item.question.removePrefix("$it: ").trim() }
        }?.takeIf { it.length >= 3 }
    }

    data class Spot(val name: String, val mapsUrl: String)

    private val mapsLink = Regex("""\[[^\]]*]\((https://www\.google\.com/maps/search/\?api=1&query=([^)\s]+))\)""")

    /** The "Don't miss" places in a trip card's plan, named from their Google Maps links, without the destination. */
    fun tripSpots(m: MemoryEntity): List<Spot> {
        val subject = subject(m) ?: return emptyList()
        val plan = Explorations.split(m.rawContent).second.firstOrNull { it.question.startsWith("${IntentActions.TRIP_PLAN}: ") }?.answer
            ?: return emptyList()
        val dest = Regex("""(?i)[\s,]*(?:\b(?:and|in|near)\b)?[\s,]*${Regex.escape(subject)}\b(?:,[^,]*)*$""")
        return mapsLink.findAll(plan).mapNotNull { mt ->
            val q = runCatching { java.net.URLDecoder.decode(mt.groupValues[2], "UTF-8") }.getOrNull() ?: return@mapNotNull null
            val name = q.replace(dest, "").trim(' ', ',', '-')
            if (name.length < 3 || name.equals(subject, true)) null else Spot(name, mt.groupValues[1])
        }.distinctBy { it.name.lowercase() }.take(6).toList()
    }

    fun searchUrl(q: String): String =
        "https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=3&prop=pageimages" +
            "&piprop=thumbnail&pithumbsize=960&gsrsearch=${URLEncoder.encode(q, "UTF-8")}"

    private val stop = setOf("the", "and", "near", "trip", "with", "from", "india")
    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in stop }.toSet()

    /** A page counts only if its title shares a real word with what was asked, so a restaurant never gets a random photo. */
    fun matches(title: String, q: String, ignore: String = ""): Boolean =
        (words(title) intersect (words(q) - words(ignore))).isNotEmpty()

    /** The best-ranked matching page's photo in a Wikipedia search response. */
    fun pick(json: String, q: String, ignore: String = ""): String? {
        val pages = JSONObject(json).optJSONObject("query")?.optJSONObject("pages") ?: return null
        return pages.keys().asSequence().map { pages.getJSONObject(it) }
            .sortedBy { it.optInt("index", 99) }
            .firstOrNull { it.optJSONObject("thumbnail") != null && matches(it.optString("title"), q, ignore) }
            ?.getJSONObject("thumbnail")?.optString("source")?.takeIf { it.startsWith("https://") }
    }

    /** Cached per subject; "" means Wikipedia has nothing, so it isn't asked again. Null on a network error. */
    suspend fun photoFor(context: Context, subject: String, near: String = ""): String? = withContext(Dispatchers.IO) {
        val key = (subject + "|" + near).lowercase()
        memo[key]?.let { return@withContext it.ifBlank { null } }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(key, null)?.let { memo[key] = it; return@withContext it.ifBlank { null } }
        val found = runCatching {
            val req = Request.Builder().url(searchUrl(listOf(subject, near).filter { it.isNotBlank() }.joinToString(" "))).header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { r -> if (!r.isSuccessful) null else pick(r.body?.string().orEmpty(), subject, near).orEmpty() }
        }.getOrNull() ?: return@withContext null
        memo[key] = found
        prefs.edit().putString(key, found).apply()
        found.ifBlank { null }
    }
}
