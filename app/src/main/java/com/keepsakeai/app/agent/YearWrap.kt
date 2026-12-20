package com.keepsakeai.app.agent

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.explore.CardContext
import com.keepsakeai.app.explore.TasteProfile
import com.keepsakeai.app.places.Together
import com.keepsakeai.app.travel.Trips
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Late December (or early January): your year in one page. Facts are counted on the phone; one AI call writes the story. */
object YearWrap {
    data class Facts(
        val year: Int, val saved: Int, val photos: Int, val outings: Int,
        val topPlaces: List<Pair<String, Int>>, val loved: List<String>, val people: List<Pair<String, Int>>,
        val trips: List<String>, val spent: Long, val topCategories: List<Pair<String, Long>>,
        val busiestMonth: String?, val done: Int, val doneExamples: List<String>, val highlightPhotos: List<String>,
    )

    private fun yearOf(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).year

    fun facts(year: Int, cards: List<MemoryEntity>, expenses: List<ExpenseEntity>, intents: List<IntentEntity>, zone: ZoneId = ZoneId.systemDefault()): Facts {
        val mine = cards.filter { yearOf(OutingJournal.takenAt(it), zone) == year }
        val outings = OutingJournal.outings(mine)
        val spend = expenses.filter { it.type == TxnType.EXPENSE && yearOf(it.timestamp, zone) == year }
        val lovedCards = mine.filter { TasteProfile.loved(it) }
        val people = mine.flatMap { Together.people(it) }.groupingBy { it.trim() }.eachCount().entries
            .sortedByDescending { it.value }.take(5).map { it.key to it.value }
        val months = mine.groupingBy { Instant.ofEpochMilli(OutingJournal.takenAt(it)).atZone(zone).monthValue }.eachCount()
        val done = intents.filter { it.status == "done" && yearOf(it.updatedAt, zone) == year }
        val highlight = (outings.map { it.photos.firstOrNull() } + lovedCards.map { it.photoUrisCsv.split(",").firstOrNull() })
            .filterNotNull().filter { it.isNotBlank() }.distinct().take(9)
        return Facts(
            year = year,
            saved = mine.size,
            photos = mine.sumOf { c -> c.photoUrisCsv.split(",").count { it.isNotBlank() } },
            outings = outings.size,
            topPlaces = outings.groupingBy { it.venue }.eachCount().entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            loved = lovedCards.map { CardContext.venueOf(it.title) }.distinct().take(6),
            people = people,
            trips = mine.mapNotNull { Trips.of(it) }.filter { t -> (t.start ?: t.end)?.year == year }.map { it.destination }.distinct().take(6),
            spent = spend.sumOf { it.amount }.toLong(),
            topCategories = spend.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount }.toLong() }
                .entries.sortedByDescending { it.value }.take(4).map { it.key to it.value },
            busiestMonth = months.maxByOrNull { it.value }?.key?.let { Month.of(it).getDisplayName(TextStyle.FULL, Locale.ENGLISH) },
            done = done.size,
            doneExamples = done.map { it.subject }.distinct().take(8),
            highlightPhotos = highlight,
        )
    }

    /** The year to wrap on [today]: from 26 Dec this year, until 7 Jan for last year. Null outside that window. */
    fun yearFor(today: LocalDate): Int? = when {
        today.monthValue == 12 && today.dayOfMonth >= 26 -> today.year
        today.monthValue == 1 && today.dayOfMonth <= 7 -> today.year - 1
        else -> null
    }

    private fun rupees(v: Long) = "₹" + String.format(Locale.ENGLISH, "%,d", v)

    fun prompt(f: Facts): String = """
        Write the user's year in review for ${f.year} from these facts: a warm, specific story in second person (8 to 12 sentences),
        then 5 bullet highlights. No hashtags, at most three emoji. Don't invent anything beyond the facts.
        Reply as JSON: {"story": ..., "highlights": [...]}
        Cards saved: ${f.saved} (${f.photos} photos); outings: ${f.outings}; busiest month: ${f.busiestMonth ?: "none"}
        Most visited: ${f.topPlaces.joinToString(", ") { "${it.first} (${it.second})" }.ifBlank { "none" }}
        Loved: ${f.loved.joinToString(", ").ifBlank { "none" }}
        Out most with: ${f.people.joinToString(", ") { "${it.first} (${it.second})" }.ifBlank { "nobody tagged" }}
        Trips: ${f.trips.joinToString(", ").ifBlank { "none" }}
        Spent: ${rupees(f.spent)}; top: ${f.topCategories.joinToString(", ") { "${it.first} ${rupees(it.second)}" }}
        Ticked off ${f.done} things, e.g. ${f.doneExamples.joinToString("; ").ifBlank { "nothing" }}
    """.trimIndent()

    fun text(f: Facts, story: String, highlights: List<String>): String = buildString {
        append(story.trim()).append("\n\n")
        highlights.forEach { append("• ").append(it.trim()).append('\n') }
        append("\nIn numbers\n")
        append("Saved: ").append(f.saved).append(" cards, ").append(f.photos).append(" photos\n")
        append("Outings: ").append(f.outings)
        if (f.topPlaces.isNotEmpty()) append(" (most: ").append(f.topPlaces.joinToString(", ") { "${it.first} ×${it.second}" }).append(')')
        append('\n')
        if (f.people.isNotEmpty()) append("Out most with: ").append(f.people.joinToString(", ") { it.first }).append('\n')
        if (f.trips.isNotEmpty()) append("Trips: ").append(f.trips.joinToString(", ")).append('\n')
        if (f.loved.isNotEmpty()) append("Loved: ").append(f.loved.joinToString(", ")).append('\n')
        append("Spent: ").append(rupees(f.spent))
        if (f.topCategories.isNotEmpty()) append(" (").append(f.topCategories.joinToString(", ") { "${it.first} ${rupees(it.second)}" }).append(')')
        append('\n')
        if (f.done > 0) append("Ticked off: ").append(f.done).append('\n')
    }

    suspend fun run(app: MindSpaceApp, force: Boolean): Int {
        val today = LocalDate.now()
        val year = yearFor(today) ?: if (force) today.year else return 0
        val inbox = AgentInbox(app)
        if (!inbox.firstTime("year:$year") && !force) return 0
        if (AgentRunner.budgetLeft(app) < 1) return 0
        val dao = app.database.dao()
        val f = facts(year, dao.getRecentMemories(8000), dao.observeAllExpenses().first(), dao.allIntents())
        if (f.saved == 0 && f.spent == 0L) return 0
        inbox.spendCall(AgentRunner.today())
        val answer = app.mindPilotClient.webAnswerRaw(prompt(f), feature = "year wrap")
        val (story, highlights) = runCatching {
            val o = JSONObject(answer!!.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
            val h = o.getJSONArray("highlights")
            o.getString("story") to List(h.length()) { h.getString(it) }
        }.getOrNull() ?: ("Here's how ${f.year} went." to emptyList())
        val action = AgentAction(
            0, AgentId.YEAR, "🎆 Your ${f.year}, in a page",
            "${f.saved} cards, ${f.outings} outings, ${f.trips.size} trips. Save it as a card?",
            tool = "save_note",
            args = JSONObject().put("title", "Your ${f.year}").put("text", text(f, story, highlights)).put("collection", "Reviews")
                .put("photos", f.highlightPhotos.joinToString(",")).put("tags", "year in review").toString(),
            key = "year:$year",
        )
        return AgentWork.propose(app, listOf(action))
    }
}
