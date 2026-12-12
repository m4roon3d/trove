package com.keepsakeai.app.agent

import android.content.Context
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.places.Releases
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * Weekly look at the world for your lists, in one web-searched AI call:
 *  - watch list: release dates and when something lands on a streaming service
 *  - things you want to buy: today's lowest price, flagging a drop of 5% or more since last week
 *  - subscriptions: the current plan price, flagging when it's above what you pay
 */
object LookOut {
    data class Watch(val title: String, val status: String, val date: LocalDate?, val where: String?)
    data class Price(val item: String, val low: Double?, val store: String?, val url: String?)
    data class Sub(val name: String, val price: Double?, val period: String?)
    data class Report(val watch: List<Watch>, val buy: List<Price>, val subs: List<Sub>)

    private const val WEEK = 7L * 86_400_000L
    private const val DROP = 0.95
    private const val RISE = 1.03

    // ── Pure parts (unit-tested) ─────────────────────────────────

    /** The first JSON object in an AI answer (which may come wrapped in prose or code fences). */
    fun parse(answer: String): Report? = runCatching {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val o = JSONObject(answer.substring(start, end + 1))
        fun arr(k: String) = o.optJSONArray(k) ?: JSONArray()
        fun JSONObject.str(k: String) = optString(k).trim().takeIf { it.isNotBlank() && it != "null" }
        fun JSONObject.num(k: String) = if (isNull(k)) null else optDouble(k).takeIf { !it.isNaN() && it > 0 }
        val w = arr("watch").let { a -> List(a.length()) { a.getJSONObject(it) } }.mapNotNull { x ->
            Watch(x.str("title") ?: return@mapNotNull null, x.str("status") ?: "unknown",
                x.str("date")?.let { d -> runCatching { LocalDate.parse(d.take(10)) }.getOrNull() }, x.str("where"))
        }
        val b = arr("buy").let { a -> List(a.length()) { a.getJSONObject(it) } }.mapNotNull { x ->
            Price(x.str("item") ?: return@mapNotNull null, x.num("low_price"), x.str("store"), x.str("url")?.takeIf { it.startsWith("http") })
        }
        val s = arr("subs").let { a -> List(a.length()) { a.getJSONObject(it) } }.mapNotNull { x ->
            Sub(x.str("name") ?: return@mapNotNull null, x.num("price"), x.str("period"))
        }
        Report(w, b, s)
    }.getOrNull()

    fun dropped(previous: Double?, now: Double?): Boolean = previous != null && now != null && now <= previous * DROP
    fun above(paying: Double?, listed: Double?): Boolean = paying != null && listed != null && listed >= paying * RISE

    private fun key(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun same(a: String, b: String) = key(a).let { x -> key(b).let { y -> x == y || x.contains(y) || y.contains(x) } }
    private fun rupees(v: Double) = "₹" + String.format(Locale.ENGLISH, "%,.0f", v)

    /** Turns a report into inbox findings; [lastPrice] is last week's price per item, updated in place. */
    fun findings(
        r: Report, watch: List<IntentEntity>, buy: List<IntentEntity>, subs: List<Pair<String, Double>>,
        lastPrice: MutableMap<String, Double>, today: LocalDate,
    ): Pair<List<AgentAction>, List<Pair<IntentEntity, Watch>>> {
        val out = mutableListOf<AgentAction>()
        val dated = mutableListOf<Pair<IntentEntity, Watch>>()
        r.watch.forEach { w ->
            val i = watch.firstOrNull { same(it.subject, w.title) } ?: return@forEach
            when {
                w.date != null && w.date.isAfter(today) -> {
                    dated += i to w
                    out += AgentAction(0, AgentId.LOOKOUT, "📅 ${i.subject}: out ${w.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))}" +
                        (w.where?.let { " on $it" } ?: ""), "On your watch list. trove will remind you the day before and on the day.",
                        key = "lookout:rel:${key(i.subject)}:${w.date}")
                }
                w.status.equals("streaming", true) && w.where != null ->
                    out += AgentAction(0, AgentId.LOOKOUT, "🍿 ${i.subject} is now on ${w.where}", "It's on your watch list.",
                        key = "lookout:out:${key(i.subject)}:${key(w.where)}")
            }
        }
        r.buy.forEach { p ->
            val i = buy.firstOrNull { same(it.subject, p.item) } ?: return@forEach
            val k = key(i.subject)
            val before = lastPrice[k]
            if (p.low != null) {
                if (dropped(before, p.low)) {
                    val title = "📉 ${i.subject}: ${rupees(p.low)}" + (p.store?.let { " at $it" } ?: "") + " (was ${rupees(before!!)})"
                    val detail = "Down ${(100 - p.low / before * 100).toInt()}% since last week. It's on your list to buy."
                    out += if (p.url != null) AgentAction(0, AgentId.LOOKOUT, title, detail, tool = "open_link",
                        args = JSONObject().put("url", p.url).put("label", p.store ?: "the deal").toString(), key = "lookout:drop:$k:${p.low.toLong()}")
                    else AgentAction(0, AgentId.LOOKOUT, title, detail, key = "lookout:drop:$k:${p.low.toLong()}")
                }
                lastPrice[k] = p.low
            }
        }
        r.subs.forEach { s ->
            val (name, paying) = subs.firstOrNull { same(it.first, s.name) } ?: return@forEach
            if (above(paying, s.price)) {
                out += AgentAction(0, AgentId.LOOKOUT, "💳 $name now ${rupees(s.price!!)}" + (s.period?.let { "/$it" } ?: ""),
                    "You last paid ${rupees(paying)}. Expect the higher charge at renewal, or review the plan.",
                    key = "lookout:sub:${key(name)}:${s.price.toLong()}")
            }
        }
        return out to dated
    }

    fun prompt(watch: List<String>, buy: List<String>, subs: List<String>, today: LocalDate): String = """
        Today is $today. The user is in India. Use Google Search and return ONLY a JSON object:
        {"watch":[{"title":..., "status":"streaming"|"in_theatres"|"dated"|"unknown", "date":"YYYY-MM-DD" or null, "where":"Netflix"|"theatres"|... or null}],
         "buy":[{"item":..., "low_price": lowest current price in INR as a number or null, "store": shop name or null, "url": product page or null}],
         "subs":[{"name":..., "price": current price of the standard individual plan in INR as a number or null, "period":"month"|"year"}]}
        For "watch", give the release or streaming date in India when one is announced; status "streaming" only if it can be watched on a service now.
        Use null when you aren't sure. Never guess prices or dates.
        Watch list: ${watch.joinToString("; ").ifBlank { "none" }}
        To buy: ${buy.joinToString("; ").ifBlank { "none" }}
        Subscriptions: ${subs.joinToString("; ").ifBlank { "none" }}
    """.trimIndent()

    // ── Run ─────────────────────────────────────────────────────

    private fun prices(context: Context) = context.getSharedPreferences("lookout", Context.MODE_PRIVATE)

    /** Weekly (or on "look now" for this agent). Returns how many findings were added. */
    suspend fun run(app: MindSpaceApp, force: Boolean = false): Int {
        val inbox = AgentInbox(app)
        val now = System.currentTimeMillis()
        if (!force && now - inbox.lastRun("lookout") < WEEK - 3_600_000L) return 0
        if (AgentRunner.budgetLeft(app) < 1) return 0
        val open = app.database.dao().openIntents()
        val released = Releases.all(app).map { it.memoryId }.toSet()
        val watch = open.filter { it.kind == "watch" && it.memoryId !in released }.take(8)
        val buy = open.filter { it.kind == "buy" || it.kind == "gift" }.take(6)
        val subs = open.filter { it.kind in setOf("sub_review", "renew") && (it.amount ?: 0.0) > 0 }
            .map { it.subject to it.amount!! }.distinctBy { key(it.first) }.take(6)
        inbox.markRun("lookout", now)
        if (watch.isEmpty() && buy.isEmpty() && subs.isEmpty()) return 0

        val today = LocalDate.now()
        inbox.spendCall(AgentRunner.today())
        val answer = app.mindPilotClient.webAnswerRaw(
            prompt(watch.map { it.subject }, buy.map { it.subject }, subs.map { "${it.first} (pays ${rupees(it.second)})" }, today),
            feature = "look-out"
        ) ?: return 0
        val report = parse(answer) ?: return 0

        val p = prices(app)
        val last = p.all.mapNotNull { (k, v) -> (v as? Float)?.let { k to it.toDouble() } }.toMap().toMutableMap()
        val (found, dated) = findings(report, watch, buy, subs, last, today)
        p.edit().apply { last.forEach { (k, v) -> putFloat(k, v.toFloat()) } }.apply()
        dated.forEach { (i, w) -> i.memoryId?.let { Releases.add(app, it, i.subject, w.date!!, w.where ?: "theatres") } }
        return AgentWork.propose(app, found)
    }
}
