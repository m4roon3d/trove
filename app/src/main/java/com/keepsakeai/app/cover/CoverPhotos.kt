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
    private const val PREFS = "cover_photos"

    /** What to look up: the trip's destination or the place you want to try. Null for other cards. */
    fun subject(m: MemoryEntity): String? {
        val items = Explorations.split(m.rawContent).second
        val labels = listOf(IntentActions.TRIP_PLAN, IntentActions.ON_MAPS)
        return items.firstNotNullOfOrNull { item ->
            labels.firstOrNull { item.question.startsWith("$it: ") }?.let { item.question.removePrefix("$it: ").trim() }
        }?.takeIf { it.length >= 3 }
    }

    fun searchUrl(q: String): String =
        "https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=3&prop=pageimages" +
            "&piprop=thumbnail&pithumbsize=800&gsrsearch=${URLEncoder.encode(q, "UTF-8")}"

    private val stop = setOf("the", "and", "near", "trip", "with", "from", "india")
    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 && it !in stop }.toSet()

    /** A page counts only if its title shares a real word with what was asked, so a restaurant never gets a random photo. */
    fun matches(title: String, q: String): Boolean = (words(title) intersect words(q)).isNotEmpty()

    /** The best-ranked matching page's photo in a Wikipedia search response. */
    fun pick(json: String, q: String): String? {
        val pages = JSONObject(json).optJSONObject("query")?.optJSONObject("pages") ?: return null
        return pages.keys().asSequence().map { pages.getJSONObject(it) }
            .sortedBy { it.optInt("index", 99) }
            .firstOrNull { it.optJSONObject("thumbnail") != null && matches(it.optString("title"), q) }
            ?.getJSONObject("thumbnail")?.optString("source")?.takeIf { it.startsWith("https://") }
    }

    /** Cached per subject; "" means Wikipedia has nothing, so it isn't asked again. Null on a network error. */
    suspend fun photoFor(context: Context, subject: String): String? = withContext(Dispatchers.IO) {
        val key = subject.lowercase()
        memo[key]?.let { return@withContext it.ifBlank { null } }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(key, null)?.let { memo[key] = it; return@withContext it.ifBlank { null } }
        val found = runCatching {
            val req = Request.Builder().url(searchUrl(subject)).header("User-Agent", "trove/1.0 (personal Android app)").build()
            client.newCall(req).execute().use { r -> if (!r.isSuccessful) null else pick(r.body?.string().orEmpty(), subject).orEmpty() }
        }.getOrNull() ?: return@withContext null
        memo[key] = found
        prefs.edit().putString(key, found).apply()
        found.ifBlank { null }
    }
}
