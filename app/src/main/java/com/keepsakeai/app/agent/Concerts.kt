package com.keepsakeai.app.agent

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.songs.PlaylistPicks
import com.keepsakeai.app.songs.SongFind
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Concerts near you over the next three months, matched to the music you save. One web-searched call a week
 * (or on "look now"); each concert offered once, your own artists first. "interested" keeps it as a card
 * with the ticket link and puts it on the agenda; "not for me" is remembered and skipped next time.
 */
object Concerts {
    data class Gig(
        val artist: String, val title: String, val venue: String, val city: String, val date: LocalDate,
        val price: String?, val url: String?, val fit: String, val why: String,
    ) {
        val key get() = "gig:" + norm("$artist $date")
    }

    const val MONTHS = 3L
    private const val WEEK = 7L * 86_400_000L
    private val dFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Who sings a saved song: "By X from …" in its summary, else "Title — X" in its title. */
    fun artistOf(m: MemoryEntity): String? =
        Regex("^By (.+?)(?: from | \\(|\\. Found|$)").find(m.aiSummary.trim())?.groupValues?.get(1)?.trim()?.ifBlank { null }
            ?: m.title.substringAfter(" — ", "").trim().ifBlank { null }

    /** Artists from saved songs, most saved first. */
    fun artists(songs: List<MemoryEntity>): List<String> {
        val counts = HashMap<String, Pair<String, Int>>()
        songs.filter { SongFind.isSong(it) }.forEach { m ->
            val who = artistOf(m) ?: return@forEach
            who.split(",", "&", " feat. ", " ft. ", " x ", " and ").map { it.trim() }.filter { it.length in 3..40 }
                .take(3).forEach { a -> val k = norm(a); counts[k] = (counts[k]?.first ?: a) to ((counts[k]?.second ?: 0) + 1) }
        }
        return counts.values.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }).map { it.first }.take(25)
    }

    fun prompt(city: String, today: LocalDate, artists: List<String>, songs: List<String>, skip: List<String>): String = """
        Today is $today. Use Google Search to find live music concerts and gigs in or near $city, India, between $today and ${today.plusMonths(MONTHS)}
        (listings on District, BookMyShow, Skillbox, Insider, venue pages and artists' tour pages). Include tours already announced.
        The user's own artists (most loved first): ${artists.joinToString(", ").ifBlank { "unknown" }}.
        Some songs they save: ${songs.take(25).joinToString("; ").ifBlank { "none" }}.
        ${if (skip.isNotEmpty()) "They said not for them: ${skip.joinToString("; ")}. Skip those and similar." else ""}
        Return ONLY JSON: {"gigs":[{"artist":..., "title": event name, "venue":..., "city":..., "date":"YYYY-MM-DD",
        "price": "₹999 onwards" or null, "url": ticket or event page or null,
        "fit": "yours" (one of their artists) | "similar" (fits their taste) | "big" (major show in town), "why": one short line}]}
        Up to 12, real and confirmed only, no guesses; best fit first.
    """.trimIndent()

    /** A second search just for international artists, bands and DJs touring the user's own city. */
    fun internationalPrompt(city: String, today: LocalDate, skip: List<String>): String = """
        Today is $today. Use Google Search to find concerts and gigs by INTERNATIONAL (non-Indian) artists, bands and DJs in or near
        $city, India, between $today and ${today.plusMonths(MONTHS)}: India legs of world tours, festivals with international headliners,
        and club nights with international acts (District, BookMyShow, Skillbox, Insider, promoters', venues' and artists' tour pages).
        ${if (skip.isNotEmpty()) "They said not for them: ${skip.joinToString("; ")}. Skip those." else ""}
        Return ONLY JSON: {"gigs":[{"artist":..., "title": event name, "venue":..., "city":..., "date":"YYYY-MM-DD",
        "price": "₹2,999 onwards" or null, "url": ticket or event page or null, "fit": "international", "why": one short line (genre, what they're known for)}]}
        Up to 10, real and confirmed only, no guesses; biggest names first.
    """.trimIndent()

    fun parse(answer: String?, today: LocalDate): List<Gig> = runCatching {
        val a = answer ?: return emptyList()
        val arr = JSONObject(a.substring(a.indexOf('{'), a.lastIndexOf('}') + 1)).getJSONArray("gigs")
        List(arr.length()) { arr.getJSONObject(it) }.mapNotNull { o ->
            fun s(k: String) = o.optString(k).trim().takeIf { it.isNotBlank() && it != "null" }
            val date = s("date")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
            if (date.isBefore(today) || date.isAfter(today.plusMonths(MONTHS))) return@mapNotNull null
            val artist = s("artist") ?: return@mapNotNull null
            Gig(artist, s("title") ?: artist, s("venue") ?: "venue tbc", s("city") ?: "", date, s("price"),
                s("url")?.takeIf { it.startsWith("http") }, s("fit") ?: "big", s("why").orEmpty())
        }.distinctBy { it.key }
    }.getOrDefault(emptyList())

    /** Your artists first, then similar, then international, then other big shows; soonest first within each. */
    fun rank(gigs: List<Gig>, artists: List<String>): List<Gig> {
        val mine = artists.map(::norm).toSet()
        fun tier(g: Gig) = when { norm(g.artist) in mine || g.fit == "yours" -> 0; g.fit == "similar" -> 1; g.fit == "international" -> 2; else -> 3 }
        return gigs.sortedWith(compareBy<Gig>({ tier(it) }, { it.date }))
    }

    /** The top [n], keeping room for up to [intl] international shows so they aren't crowded out. */
    fun pick(ranked: List<Gig>, n: Int = 10, intl: Int = 4): List<Gig> {
        val international = ranked.filter { it.fit == "international" }.take(intl)
        val rest = ranked.filter { it !in international }.take(n - international.size)
        return ranked.filter { it in rest || it in international }
    }

    fun action(g: Gig, artists: List<String>): AgentAction {
        val mine = norm(g.artist) in artists.map(::norm).toSet() || g.fit == "yours"
        val head = when {
            mine -> "🎤 ${g.artist} live"
            g.fit == "international" -> "🎸 ${g.artist} live"
            else -> "🎶 ${g.title}"
        }
        return AgentAction(
            0, AgentId.CONCERTS, "$head · ${g.date.format(dFmt)}, ${g.venue}",
            listOfNotNull(g.price, g.why.ifBlank { null }).joinToString(" · ") + ". Keep it on your list?",
            tool = "concert_interested",
            args = JSONObject().put("title", "${g.artist} — ${g.venue}").put("date", g.date.toString()).put("venue", g.venue)
                .put("city", g.city).put("price", g.price ?: "").put("url", g.url ?: "").put("why", g.why).put("event", g.title).toString(),
            key = g.key,
        )
    }

    suspend fun run(app: MindSpaceApp, force: Boolean): Int {
        val inbox = AgentInbox(app)
        val now = System.currentTimeMillis()
        if (!force && now - inbox.lastRun("concerts") < WEEK - 3_600_000L) return 0
        if (AgentRunner.budgetLeft(app) < 2) return 0
        val city = com.keepsakeai.app.weather.WeatherRepo.cached(app)?.place?.substringBefore(",")?.trim()?.ifBlank { null } ?: return 0
        inbox.markRun("concerts", now)
        val songs = app.database.dao().getRecentMemories(3000).filter { SongFind.isSong(it) }
        val artists = artists(songs)
        val skip = inbox.all().filter { it.agent == AgentId.CONCERTS && it.status == AgentAction.DISMISSED }.map { it.title }.takeLast(15)
        val today = LocalDate.now()
        inbox.spendCall(AgentRunner.today())
        val local = parse(app.mindPilotClient.webAnswerRaw(prompt(city, today, artists, PlaylistPicks.tasteLines(songs, 25), skip), "concerts"), today)
        inbox.spendCall(AgentRunner.today())
        val intl = parse(app.mindPilotClient.webAnswerRaw(internationalPrompt(city, today, skip), "concerts (international)"), today)
            .map { it.copy(fit = if (norm(it.artist) in artists.map(::norm).toSet()) "yours" else "international") }
        val gigs = pick(rank((local + intl).distinctBy { it.key }, artists))
        return AgentWork.propose(app, gigs.map { action(it, artists) })
    }
}
