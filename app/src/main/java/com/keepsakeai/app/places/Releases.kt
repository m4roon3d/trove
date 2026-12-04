package com.keepsakeai.app.places

import android.content.Context
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.notify.Notifier
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Release-day reminders for films and shows on the watch list that aren't out yet.
 * The AI writes [[release: 2026-12-19 | theatres]] in the "where to watch" answer; trove keeps the date and
 * reminds you the day before and on the day. [[showtimes: Title]] becomes booking links.
 */
object Releases {
    data class Release(val memoryId: Long, val title: String, val date: LocalDate, val where: String, val sent: Set<String> = emptySet())

    private val releaseMarker = Regex("""\[\[\s*release\s*:\s*([^\]\[]{4,120}?)\s*]]""", RegexOption.IGNORE_CASE)
    private val showtimesMarker = Regex("""\[\[\s*showtimes\s*:\s*([^\]\[]{1,120}?)\s*]]""", RegexOption.IGNORE_CASE)
    private val pretty = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

    private fun enc(s: String) = URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20")

    fun showtimesLinks(title: String): String =
        "[Showtimes near you](https://www.google.com/search?q=${enc("$title showtimes")}) · [BookMyShow](https://in.bookmyshow.com/) · [District](https://www.district.in/)"

    /** Pulls the release date out of an answer and writes it as a readable line. */
    fun extract(answer: String): Pair<String, Pair<LocalDate, String>?> {
        var found: Pair<LocalDate, String>? = null
        val text = releaseMarker.replace(answer) { m ->
            val bits = m.groupValues[1].split('|').map { it.trim() }
            val date = runCatching { LocalDate.parse(bits[0]) }.getOrNull() ?: return@replace ""
            val where = bits.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "theatres"
            if (found == null) found = date to where
            "**Releases**: ${date.format(pretty)} in $where. trove will remind you the day before and on the day."
        }
        return text to found
    }

    fun expandShowtimes(content: String): String = showtimesMarker.replace(content) { showtimesLinks(it.groupValues[1]) }

    /** Which reminder is due today, if any: "eve" the day before, "day" on the day (or up to 2 days after, if missed). */
    fun due(r: Release, today: LocalDate): String? = when {
        today == r.date.minusDays(1) && "eve" !in r.sent -> "eve"
        !today.isBefore(r.date) && !today.isAfter(r.date.plusDays(2)) && "day" !in r.sent -> "day"
        else -> null
    }

    fun message(r: Release, stage: String): Pair<String, String> {
        val theatres = r.where.contains("theat", true) || r.where.contains("cinema", true)
        return when (stage) {
            "eve" -> "${r.title} is out tomorrow" to (if (theatres) "In theatres from tomorrow. Book a show for the weekend?" else "Arrives on ${r.where} tomorrow.")
            else -> (if (theatres) "${r.title} is in theatres now" else "${r.title} is now on ${r.where}") to
                (if (theatres) "It's on your watch list. Tap for showtimes." else "It's on your watch list. Tick it off once you've watched it.")
        }
    }

    // --- store ---
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("releases", Context.MODE_PRIVATE)

    fun all(context: Context): List<Release> = runCatching {
        val arr = JSONArray(prefs(context).getString("items", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val sent = o.optJSONArray("sent")?.let { s -> List(s.length()) { s.getString(it) }.toSet() } ?: emptySet()
            Release(o.getLong("id"), o.getString("title"), LocalDate.parse(o.getString("date")), o.optString("where", "theatres"), sent)
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, items: List<Release>) {
        val arr = JSONArray()
        items.takeLast(100).forEach { r ->
            arr.put(JSONObject().put("id", r.memoryId).put("title", r.title).put("date", r.date.toString()).put("where", r.where).put("sent", JSONArray(r.sent.toList())))
        }
        prefs(context).edit().putString("items", arr.toString()).apply()
    }

    fun add(context: Context, memoryId: Long, title: String, date: LocalDate, where: String) =
        save(context, all(context).filterNot { it.memoryId == memoryId } + Release(memoryId, title, date, where))

    /** Run from the daily worker: sends what's due and forgets releases more than a week old. */
    suspend fun check(app: MindSpaceApp, today: LocalDate = LocalDate.now()) {
        val items = all(app)
        if (items.isEmpty()) return
        val memories = app.database.dao().getRecentMemories(2000).associateBy { it.id }
        val kept = items.filter { !today.isAfter(it.date.plusDays(7)) }.map { r ->
            val m = memories[r.memoryId] ?: return@map r.copy(sent = setOf("eve", "day"))
            if (BucketList.isDone(m)) return@map r
            val stage = due(r, today) ?: return@map r
            val (title, text) = message(r, stage)
            Notifier.show(app, Notifier.REMINDERS, ("release${r.memoryId}$stage").hashCode(), title, text, openMemoryId = r.memoryId)
            com.keepsakeai.app.delight.NewForYou.add(app, title, text, r.memoryId)
            r.copy(sent = r.sent + stage + (if (stage == "day") setOf("eve") else emptySet()))
        }
        save(app, kept)
    }
}
