package com.keepsakeai.app.agent

import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.data.preferences.Todo
import org.json.JSONObject
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The agents' rule-based eyes: findings that need no AI (price rises, new subscriptions, double charges, refunds to
 * chase, return windows, stale to-dos, poor titles, duplicates). Pure, unit-tested; each finding becomes an
 * [AgentAction] with a stable key so it's only raised once.
 */
object Watchers {
    private const val DAY = 86_400_000L

    private fun rupees(v: Double) = "₹" + NumberFormat.getIntegerInstance(Locale("en", "IN")).format(v.roundToInt())
    private fun dayOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val whenFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    private fun median(xs: List<Double>): Double = xs.sorted().let { s -> if (s.isEmpty()) 0.0 else if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
    private fun key(m: String) = m.trim().lowercase(Locale.ROOT)

    private val subscriptionish = Regex(
        """\b(apple|itunes|google play|youtube|netflix|spotify|prime|hotstar|jiocinema|zee5|sonyliv|claude|anthropic|chatgpt|openai|""" +
            """icloud|microsoft|office|adobe|canva|notion|github|dropbox|linkedin|swiggy one|zomato gold|cult|gym|subscription|membership|premium)\b""",
        RegexOption.IGNORE_CASE
    )

    // ── Money ─────────────────────────────

    fun money(expenses: List<ExpenseEntity>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<AgentAction> {
        val out = mutableListOf<AgentAction>()
        val spends = expenses.filter { it.type == TxnType.EXPENSE && it.amount > 0 }
        val byMerchant = spends.groupBy { key(it.merchant) }.filterKeys { it.isNotBlank() && !it.endsWith(" payment") && it != "cash withdrawal" }

        for ((k, items) in byMerchant) {
            val byDay = items.sortedBy { it.timestamp }.distinctBy { dayOf(it.timestamp, zone) }
            val last = byDay.last()
            val recent = now - last.timestamp in 0..(10 * DAY)
            val name = last.merchant.trim()

            // A regular charge that just went up (or down).
            if (recent && byDay.size >= 3) {
                val before = byDay.dropLast(1).takeLast(4).map { it.amount }
                val typical = median(before)
                val steady = before.all { abs(it - typical) / typical <= 0.08 }
                val change = last.amount - typical
                if (steady && abs(change) >= 20 && abs(change) / typical >= 0.05) {
                    val up = change > 0
                    out += AgentAction(
                        0, AgentId.MONEY,
                        "$name went ${if (up) "up" else "down"} from ${rupees(typical)} to ${rupees(last.amount)}",
                        if (up) "Your regular $name charge is ${rupees(change)} more than before (${dayOf(last.timestamp, zone).format(shortDay)}). Worth checking the plan."
                        else "Your regular $name charge dropped by ${rupees(-change)}.",
                        if (up) "add_todo" else "note",
                        if (up) JSONObject().put("text", "Check the $name price rise (now ${rupees(last.amount)})").toString() else "{}",
                        key = "money:rise:$k:${dayOf(last.timestamp, zone)}",
                    )
                }
            }

            // A first charge from something that's usually a subscription.
            if (recent && byDay.size == 1 && subscriptionish.containsMatchIn(name)) {
                out += AgentAction(
                    0, AgentId.MONEY, "New subscription? $name ${rupees(last.amount)}",
                    "First charge from $name on ${dayOf(last.timestamp, zone).format(shortDay)}. If it's a trial or something you don't need, cancel before it renews.",
                    "add_todo", JSONObject().put("text", "Keep or cancel $name (${rupees(last.amount)})?")
                        .put("due", dayOf(last.timestamp + 20 * DAY, zone).toString()).toString(),
                    key = "money:new:$k",
                )
            }
        }

        // The same amount to the same place twice within a few hours.
        spends.filter { now - it.timestamp in 0..(3 * DAY) && it.amount >= 100 }
            .groupBy { key(it.merchant) to it.amount }
            .filter { (_, v) -> v.size >= 2 }
            .forEach { (kk, v) ->
                val s = v.sortedBy { it.timestamp }
                val pair = s.zipWithNext().firstOrNull { (a, b) -> b.timestamp - a.timestamp in 60_000L..(6 * 60 * 60_000L) } ?: return@forEach
                out += AgentAction(
                    0, AgentId.MONEY, "Charged twice? ${pair.second.merchant} ${rupees(kk.second)}",
                    "Two payments of ${rupees(kk.second)} to ${pair.second.merchant} within ${((pair.second.timestamp - pair.first.timestamp) / 60_000L)} minutes. If you only paid once, raise it with them or your bank.",
                    key = "money:double:${kk.first}:${pair.second.timestamp / 60_000L}",
                )
            }
        return out
    }

    // ── Refunds and return windows, from receipts and order emails ─────────────────────────────

    private val refund = Regex(
        """refund\s+(?:of\s+|amount\s+(?:of\s+)?)?(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.\d{1,2})?)[^.\n]{0,80}?\b(initiated|processed|issued|will be credited|has been credited|approved)""",
        RegexOption.IGNORE_CASE
    )
    private val refundAlt = Regex(
        """(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.\d{1,2})?)[^.\n]{0,40}?\brefund\b[^.\n]{0,40}?\b(initiated|processed|issued|will be credited|approved)""",
        RegexOption.IGNORE_CASE
    )
    private val returnBy = Regex(
        """(?:return|replacement|exchange)(?:\s+(?:window|period|policy|eligible|eligibility|request))?[^.\n]{0,40}?\b(?:till|until|by|before|ends on|closes on|valid till|ends)\s+(.{4,24})""",
        RegexOption.IGNORE_CASE
    )

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private fun month(s: String) = months.indexOf(s.take(3).lowercase(Locale.ROOT)).takeIf { it >= 0 }?.plus(1)

    /** "12 Dec 2026", "12th December", "Dec 12, 2026", "12/12/2026" (day first) → a date, the next one if no year. */
    fun parseDate(text: String, today: LocalDate): LocalDate? {
        val t = text.trim()
        Regex("""^(\d{1,2})(?:st|nd|rd|th)?[\s\-/.,]+([A-Za-z]{3,9})\.?(?:[\s\-/.,]+(\d{4}))?""").find(t)?.let { m ->
            val mo = month(m.groupValues[2]) ?: return@let
            return build(m.groupValues[3].toIntOrNull(), mo, m.groupValues[1].toInt(), today)
        }
        Regex("""^([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?""").find(t)?.let { m ->
            val mo = month(m.groupValues[1]) ?: return@let
            return build(m.groupValues[3].toIntOrNull(), mo, m.groupValues[2].toInt(), today)
        }
        Regex("""^(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{2,4})""").find(t)?.let { m ->
            val y = m.groupValues[3].toInt().let { if (it < 100) 2000 + it else it }
            return build(y, m.groupValues[2].toInt(), m.groupValues[1].toInt(), today)
        }
        Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(t)?.let { m ->
            return build(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(), today)
        }
        return null
    }

    private fun build(year: Int?, month: Int, day: Int, today: LocalDate): LocalDate? = runCatching {
        if (year != null) LocalDate.of(year, month, day)
        else LocalDate.of(today.year, month, day).let { if (it.isBefore(today.minusDays(30))) it.plusYears(1) else it }
    }.getOrNull()

    fun receipts(memories: List<MemoryEntity>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<AgentAction> {
        val out = mutableListOf<AgentAction>()
        val today = dayOf(now, zone)
        memories.filter { now - it.createdAt in 0..(45 * DAY) }.forEach { m ->
            val text = "${m.title}\n${m.rawContent}"
            (refund.find(text) ?: refundAlt.find(text))?.let { r ->
                val amount = r.groupValues[1].replace(",", "").toDoubleOrNull() ?: return@let
                if (r.groupValues[2].equals("has been credited", true)) return@let
                val check = dayOf(m.createdAt, zone).plusDays(7)
                if (check.isBefore(today)) return@let
                out += AgentAction(
                    0, AgentId.MONEY, "Chase the ${rupees(amount)} refund: ${m.title.take(50)}",
                    "A refund was started on ${dayOf(m.createdAt, zone).format(shortDay)}. trove can remind you to check it arrived.",
                    "add_reminder", JSONObject().put("title", "Has the ${rupees(amount)} refund (${m.title.take(40)}) arrived?")
                        .put("when", check.atTime(10, 0).format(whenFmt)).toString(),
                    key = "money:refund:${m.id}",
                )
            }
            returnBy.find(text)?.let { r ->
                val last = parseDate(r.groupValues[1], dayOf(m.createdAt, zone)) ?: return@let
                if (last.isBefore(today) || last.isAfter(today.plusDays(60))) return@let
                val remind = last.minusDays(2).let { if (it.isBefore(today)) today else it }
                out += AgentAction(
                    0, AgentId.MONEY, "Return window closes ${last.format(shortDay)}: ${m.title.take(50)}",
                    "If you might send it back, decide before then.",
                    "add_reminder", JSONObject().put("title", "Last days to return: ${m.title.take(60)} (until ${last.format(shortDay)})")
                        .put("when", remind.atTime(10, 0).format(whenFmt)).toString(),
                    key = "money:return:${m.id}",
                )
            }
        }
        return out
    }

    // ── Tidy-up ─────────────────────────────

    private val poorTitle = Regex("""^(https?://|www\.|photo$|image$|untitled|note$|screenshot|img[_-]?\d|vid[_-]?\d|\d+$)""", RegexOption.IGNORE_CASE)

    fun tidy(memories: List<MemoryEntity>, todos: List<Todo>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<AgentAction> {
        val out = mutableListOf<AgentAction>()
        todos.filter { !it.done && it.due != null && now - it.due > 21 * DAY }.take(8).forEach { t ->
            out += AgentAction(
                0, AgentId.TIDY, "Still need: ${t.text.take(70)}?",
                "It was due ${dayOf(t.due!!, zone).format(shortDay)}. Mark it done if it's sorted or no longer matters.",
                "close_todo", JSONObject().put("id", t.id).toString(), key = "tidy:stale:${t.id}",
            )
        }
        memories.filter { (poorTitle.containsMatchIn(it.title.trim()) || it.title.trim().length < 4) && it.aiSummary.isNotBlank() }.take(8).forEach { m ->
            val better = m.aiSummary.split(Regex("""[.!?\n]""")).first().trim().split(Regex("""\s+""")).take(8).joinToString(" ").trimEnd(',', ';', ':')
            if (better.length >= 6 && !better.equals(m.title, true)) out += AgentAction(
                0, AgentId.TIDY, "Rename \"${m.title.take(40)}\" to \"$better\"", "A clearer title makes it easier to find.",
                "rename_card", JSONObject().put("id", m.id).put("title", better).toString(), key = "tidy:title:${m.id}",
            )
        }
        memories.filter { !it.sourceUrl.isNullOrBlank() }.groupBy { it.sourceUrl!!.substringBefore("?").trimEnd('/') }
            .filter { it.value.size >= 2 }.values.take(5).forEach { twins ->
                val first = twins.minByOrNull { it.createdAt }!!
                out += AgentAction(
                    0, AgentId.TIDY, "Saved twice: ${first.title.take(60)}",
                    "The same link is saved ${twins.size} times. Open one and delete the extra if you like.",
                    key = "tidy:dupe:${twins.map { it.id }.sorted().joinToString("-")}",
                )
            }
        return out
    }
}
