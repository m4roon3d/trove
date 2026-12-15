package com.keepsakeai.app.agent

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.explore.CardContext
import com.keepsakeai.app.places.Together
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Notices an outing (photos from one café, restaurant or place within a few hours) and offers a short journal
 * entry for it: where, what you had, who you were with and what you spent, with the photos together on one card.
 */
object OutingJournal {
    data class Outing(val cards: List<MemoryEntity>, val start: Long, val end: Long, val venue: String) {
        val key get() = "journal:" + cards.minOf { it.id }
        val photos get() = cards.flatMap { it.photoUrisCsv.split(",").map(String::trim).filter(String::isNotBlank) }.distinct()
        val people get() = cards.flatMap { Together.people(it) }.distinct()
    }

    private const val HOUR = 3_600_000L
    private val takenFmt = SimpleDateFormat("EEE d MMM yyyy, h:mm a", Locale.ENGLISH)

    /** When the photo was taken (from its saved text), else when the card was made. */
    fun takenAt(m: MemoryEntity): Long =
        Regex("Taken: ([^\\n]+)").find(m.rawContent)?.groupValues?.get(1)?.trim()
            ?.let { runCatching { takenFmt.parse(it)?.time }.getOrNull() } ?: m.createdAt

    private fun metres(a: MemoryEntity, b: MemoryEntity): Double {
        val la = a.lat ?: return Double.MAX_VALUE; val lb = b.lat ?: return Double.MAX_VALUE
        val dx = (b.lng!! - a.lng!!) * 111_320 * cos(Math.toRadians(la)); val dy = (lb - la) * 110_540
        return sqrt(dx * dx + dy * dy)
    }

    private fun isOuting(m: MemoryEntity): Boolean {
        if (m.photoUrisCsv.isBlank() || m.lat == null || m.lng == null) return false
        val k = CardContext.kind(m.title, m.aiSummary, m.tagsCsv, m.rawContent, m.collectionName, true, true, false)
        return (k == CardContext.Kind.DINING || k == CardContext.Kind.PLACE) && "outing journal" !in m.tagsCsv
    }

    /** Groups photo cards into outings: same spot (within 300 m) and within 4 hours of the last photo. */
    fun outings(cards: List<MemoryEntity>): List<Outing> {
        val list = cards.filter(::isOuting).sortedBy(::takenAt)
        val out = mutableListOf<MutableList<MemoryEntity>>()
        list.forEach { m ->
            val g = out.lastOrNull()
            if (g != null && takenAt(m) - takenAt(g.last()) <= 4 * HOUR && g.any { metres(it, m) <= 300 }) g += m else out += mutableListOf(m)
        }
        return out.filter { g -> g.size >= 2 || g.single().photoUrisCsv.split(",").count { it.isNotBlank() } >= 3 }
            .map { g ->
                val venue = g.groupingBy { CardContext.venueOf(it.title) }.eachCount().maxByOrNull { it.value }!!.key
                Outing(g, takenAt(g.first()), takenAt(g.last()), venue)
            }
    }

    /** What was spent there: a payment from an hour before to three hours after, the venue's name first. */
    fun spend(o: Outing, expenses: List<ExpenseEntity>): ExpenseEntity? {
        val near = expenses.filter { it.timestamp in (o.start - HOUR)..(o.end + 3 * HOUR) && it.type == "EXPENSE" }
        val words = o.venue.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.length >= 4 }
        return near.firstOrNull { e -> words.any { w -> e.merchant.lowercase(Locale.ROOT).contains(w) } }
            ?: near.filter { it.category == "Food" }.maxByOrNull { it.amount }
    }

    fun prompt(o: Outing, spent: ExpenseEntity?): String = """
        Write a short, warm personal journal entry (3 to 5 sentences, first person, no hashtags, no emoji) about this outing,
        from these notes about photos taken there. Don't invent details beyond them. Then on a new line, a title of at most 6 words.
        Reply as JSON: {"title": ..., "entry": ...}
        When: ${SimpleDateFormat("EEEE d MMM, h:mm a", Locale.ENGLISH).format(o.start)}
        Where: ${o.venue}
        ${if (o.people.isNotEmpty()) "With: ${o.people.joinToString(", ")}" else ""}
        ${spent?.let { "Spent: ₹${it.amount.toLong()} at ${it.merchant}" } ?: ""}
        Photos: ${o.cards.joinToString(" | ") { "${it.title}: ${it.aiSummary.take(220)}" }}
    """.trimIndent()

    fun parse(answer: String?): Pair<String, String>? = runCatching {
        val a = answer ?: return null
        val o = JSONObject(a.substring(a.indexOf('{'), a.lastIndexOf('}') + 1))
        val t = o.optString("title").trim(); val e = o.optString("entry").trim()
        if (t.isBlank() || e.length < 30) null else t.take(80) to e
    }.getOrNull()

    /** The journal card's text: the entry, then the facts. */
    fun text(o: Outing, entry: String, spent: ExpenseEntity?): String = buildString {
        append(entry).append("\n\n")
        append("Where: ").append(o.venue).append('\n')
        append("When: ").append(SimpleDateFormat("EEE d MMM yyyy, h:mm a", Locale.ENGLISH).format(o.start)).append('\n')
        if (o.people.isNotEmpty()) append("With: ").append(o.people.joinToString(", ")).append('\n')
        spent?.let { append("Spent: ₹").append(String.format(Locale.ENGLISH, "%,d", it.amount.toLong())).append(" at ").append(it.merchant).append('\n') }
        append("From: ").append(o.cards.joinToString(" · ") { it.title })
    }

    /** Daily: outings that ended 2+ hours ago in the last 4 days, one AI call each (at most 2 a run). */
    suspend fun run(app: MindSpaceApp): Int {
        val inbox = AgentInbox(app)
        val now = System.currentTimeMillis()
        val dao = app.database.dao()
        val recent = dao.getRecentMemories(300).filter { now - it.createdAt < 5 * 24 * HOUR }
        val fresh = outings(recent).filter { now - it.end in (2 * HOUR)..(4 * 24 * HOUR) && !inbox.seen(it.key) }.take(2)
        if (fresh.isEmpty()) return 0
        val expenses = dao.observeAllExpenses().first()
        val found = fresh.mapNotNull { o ->
            if (AgentRunner.budgetLeft(app) < 1) return@mapNotNull null
            val spent = spend(o, expenses)
            inbox.spendCall(AgentRunner.today())
            val (title, entry) = parse(app.mindPilotClient.webAnswerRaw(prompt(o, spent), feature = "outing journal"))
                ?: ("${o.venue}, ${SimpleDateFormat("d MMM", Locale.ENGLISH).format(o.start)}" to "An outing at ${o.venue}.")
            inbox.firstTime(o.key)
            AgentAction(
                0, AgentId.JOURNAL, "📓 Journal: $title", "${o.photos.size} photos at ${o.venue}" + (spent?.let { ", ₹${it.amount.toLong()} spent" } ?: "") + ". Save it as one journal card?",
                tool = "save_note",
                args = JSONObject().put("title", title).put("text", text(o, entry, spent)).put("collection", "Journal")
                    .put("photos", o.photos.joinToString(",")).put("tags", (listOf("outing journal") + o.people.map { Together.PREFIX + it }).joinToString(","))
                    .put("lat", o.cards.first().lat).put("lng", o.cards.first().lng).put("created", o.start).toString(),
                key = o.key,
            )
        }
        return AgentWork.propose(app, found)
    }
}
