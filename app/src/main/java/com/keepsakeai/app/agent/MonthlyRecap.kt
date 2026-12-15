package com.keepsakeai.app.agent

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.explore.TasteProfile
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** On the 1st, a short story of last month: places, highlights, money and what got done, with a few photos. */
object MonthlyRecap {
    data class Facts(
        val month: YearMonth, val saved: Int, val photos: Int, val outings: List<String>, val loved: List<String>,
        val spent: Long, val topCategories: List<Pair<String, Long>>, val done: List<String>, val highlightPhotos: List<String>,
    ) {
        val name get() = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }

    private fun inMonth(ms: Long, m: YearMonth, zone: ZoneId) = YearMonth.from(java.time.Instant.ofEpochMilli(ms).atZone(zone)) == m

    fun facts(m: YearMonth, cards: List<MemoryEntity>, expenses: List<ExpenseEntity>, intents: List<IntentEntity>, zone: ZoneId = ZoneId.systemDefault()): Facts {
        val mine = cards.filter { inMonth(OutingJournal.takenAt(it), m, zone) }
        val outings = OutingJournal.outings(mine)
        val spend = expenses.filter { it.type == TxnType.EXPENSE && inMonth(it.timestamp, m, zone) }
        val loved = mine.filter { TasteProfile.loved(it) }.map { com.keepsakeai.app.explore.CardContext.venueOf(it.title) }.distinct()
        val highlight = (outings.map { o -> o.photos.firstOrNull() } + mine.filter { TasteProfile.loved(it) }.map { it.photoUrisCsv.split(",").firstOrNull() })
            .filterNotNull().filter { it.isNotBlank() }.distinct().take(6)
        return Facts(
            m, mine.size, mine.sumOf { c -> c.photoUrisCsv.split(",").count { it.isNotBlank() } },
            outings.map { it.venue }.distinct().take(8), loved.take(5),
            spend.sumOf { it.amount }.toLong(),
            spend.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount }.toLong() }.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value },
            intents.filter { it.status == "done" && inMonth(it.updatedAt, m, zone) }.map { it.subject }.distinct().take(10),
            highlight,
        )
    }

    private fun rupees(v: Long) = "₹" + String.format(Locale.ENGLISH, "%,d", v)

    fun prompt(f: Facts): String = """
        Write the user's monthly recap for ${f.name} ${f.month.year} from these facts, as a short warm story in second person (5 to 8 sentences),
        then 3 bullet highlights. No hashtags, at most two emoji. Don't invent anything beyond the facts.
        Reply as JSON: {"story": ..., "highlights": [..., ..., ...]}
        Cards saved: ${f.saved} (${f.photos} photos)
        Outings: ${f.outings.joinToString(", ").ifBlank { "none" }}
        Loved: ${f.loved.joinToString(", ").ifBlank { "none" }}
        Spent: ${rupees(f.spent)}; top: ${f.topCategories.joinToString(", ") { "${it.first} ${rupees(it.second)}" }}
        Ticked off: ${f.done.joinToString("; ").ifBlank { "nothing" }}
    """.trimIndent()

    fun text(f: Facts, story: String, highlights: List<String>): String = buildString {
        append(story.trim()).append("\n\n")
        highlights.forEach { append("• ").append(it.trim()).append('\n') }
        append('\n')
        append("Saved: ").append(f.saved).append(" cards, ").append(f.photos).append(" photos\n")
        if (f.outings.isNotEmpty()) append("Out at: ").append(f.outings.joinToString(", ")).append('\n')
        append("Spent: ").append(rupees(f.spent))
        if (f.topCategories.isNotEmpty()) append(" (").append(f.topCategories.joinToString(", ") { "${it.first} ${rupees(it.second)}" }).append(')')
        append('\n')
        if (f.done.isNotEmpty()) append("Ticked off: ").append(f.done.joinToString(", ")).append('\n')
    }

    /** From the 1st to the 5th, once a month. */
    suspend fun run(app: MindSpaceApp, force: Boolean): Int {
        val today = LocalDate.now()
        if (!force && today.dayOfMonth > 5) return 0
        val month = YearMonth.from(today).minusMonths(1)
        val inbox = AgentInbox(app)
        if (!inbox.firstTime("recap:$month") && !force) return 0
        if (AgentRunner.budgetLeft(app) < 1) return 0
        val dao = app.database.dao()
        val f = facts(month, dao.getRecentMemories(3000), dao.observeAllExpenses().first(), dao.allIntents())
        if (f.saved == 0 && f.spent == 0L) return 0
        inbox.spendCall(AgentRunner.today())
        val answer = app.mindPilotClient.webAnswerRaw(prompt(f), feature = "monthly recap")
        val (story, highlights) = runCatching {
            val o = JSONObject(answer!!.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
            val h = o.getJSONArray("highlights")
            o.getString("story") to List(h.length()) { h.getString(it) }
        }.getOrNull() ?: ("Here's how ${f.name} went." to emptyList())
        val action = AgentAction(
            0, AgentId.RECAP, "🗞️ Your ${f.name}, in a page", "${f.saved} cards, ${f.outings.size} outings, ${rupees(f.spent)} spent. Save it as a recap card?",
            tool = "save_note",
            args = JSONObject().put("title", "Your ${f.name} ${f.month.year}").put("text", text(f, story, highlights)).put("collection", "Reviews")
                .put("photos", f.highlightPhotos.joinToString(",")).put("tags", "monthly recap").toString(),
            key = "recap:$month",
        )
        return AgentWork.propose(app, listOf(action))
    }
}
