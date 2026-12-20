package com.keepsakeai.app.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** trove's agents. Each can be turned off, and each can be trusted to do its safe actions without asking. */
enum class AgentId(val label: String, val emoji: String, val about: String) {
    PILOT("Pilot", "✨", "Does multi-step jobs you ask for in Pilot's agent mode."),
    MONEY("Money watchdog", "💸", "New subscriptions, price rises, double charges, refunds to chase, return windows."),
    COMPARE("Shortlist comparer", "⚖️", "Compares stays, flats or places you've saved for the same thing."),
    TRIP("Trip agent", "🧳", "Before a trip: plan, weather, packing, check-in reminders, saved places there."),
    FOLLOWUP("Follow-ups", "🔁", "Promises in your notes (\"call him Friday\") turned into to-dos."),
    PEOPLE("Gift concierge", "🎁", "Three weeks before a birthday: three gifts that fit them, with prices and links. Look-out watches the prices."),
    CONCERTS("Concerts near you", "🎤", "Weekly: concerts in your city over the next three months, matched to the music you save."),
    YEAR("Your year", "🎆", "From 26 December: your year in one page, with the places, people, trips and photos that made it."),
    KEEP("Keep in touch", "👋", "Now and then, someone you used to see often and haven't for a while, with a call or WhatsApp button."),
    RECAP("Monthly recap", "🗞️", "On the 1st, a short story of last month: places, highlights, money and what got done, with photos."),
    PAPERS("Paperwork scout", "🗂️", "Weekly: policies, IDs, warranties and certificates on your phone with an end date, kept as expiries. Reads text on the phone only."),
    EAT("Where to eat", "🍽️", "In the evening, on tap: three places for tonight from your taste, who you're with, what's open and the weather."),
    RENEW("Renewals helper", "🪪", "Before a passport, licence, insurance or similar ends, looks up how to renew it and when to start."),
    SPLIT("Split & settle", "💸", "After an outing with people where you paid, offers to split it and tracks each share until it comes in."),
    WEEKEND("Weekend planner", "🗓️", "On Friday evening, plans your weekend from your list, the weather, your calendar and what's open."),
    JOURNAL("Outing journal", "📓", "After photos from a café, restaurant or place, offers a short journal entry with the photos, who you were with and what you spent."),
    LOOKOUT("Look-out", "🔭", "Weekly web check on your lists: release dates, price drops on things you want, subscription price rises."),
    TIDY("Weekly tidy-up", "🧹", "Duplicates, poor titles, stale to-dos, and a short review of your week."),
}

/**
 * Something an agent wants to do or wants you to know. Safe actions can run on their own when you allow it;
 * everything else waits here for approve. Done actions can be undone.
 */
data class AgentAction(
    val id: Long,
    val agent: AgentId,
    /** What it is, in a line: "Add to-do: Cancel Apple subscription?" */
    val title: String,
    /** Why, in a sentence or two. */
    val detail: String = "",
    /** The tool to run on approve, or "note" for a finding with nothing to do. */
    val tool: String = "note",
    val args: String = "{}",
    val status: String = PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    /** What undo needs, filled in when the action runs. */
    val undo: String? = null,
    /** Stops the same finding coming back after you dismiss it. */
    val key: String = "",
) {
    val actionable get() = tool != "note"

    companion object {
        const val PENDING = "pending"
        const val DONE = "done"
        const val DISMISSED = "dismissed"
        const val UNDONE = "undone"
    }
}

/** One agent run, for the log: what it was asked, what it did, what it came back with. */
data class AgentRun(val id: Long, val agent: AgentId, val goal: String, val at: Long, val steps: List<String>, val summary: String)

class AgentInbox(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("agents", Context.MODE_PRIVATE)

    // ── Actions ─────────────────────────────

    fun all(): List<AgentAction> = runCatching {
        val arr = JSONArray(prefs.getString("actions", "[]"))
        List(arr.length()) { i -> fromJson(arr.getJSONObject(i)) }.filterNotNull()
    }.getOrDefault(emptyList())

    fun pending() = all().filter { it.status == AgentAction.PENDING }.sortedByDescending { it.createdAt }

    private fun save(list: List<AgentAction>) {
        // Keep it small: everything pending, and the last 80 settled ones.
        val keep = list.filter { it.status == AgentAction.PENDING } +
            list.filter { it.status != AgentAction.PENDING }.sortedByDescending { it.createdAt }.take(80)
        val arr = JSONArray()
        keep.forEach { arr.put(toJson(it)) }
        prefs.edit().putString("actions", arr.toString()).apply()
    }

    /** Adds [a] unless the same finding ([AgentAction.key]) is already here, waiting or dismissed. Returns it if added. */
    fun propose(a: AgentAction): AgentAction? {
        val list = all()
        if (a.key.isNotBlank() && list.any { it.key == a.key }) return null
        val id = (list.maxOfOrNull { it.id } ?: 0L) + 1
        val added = a.copy(id = id)
        save(list + added)
        return added
    }

    fun update(id: Long, f: (AgentAction) -> AgentAction) = save(all().map { if (it.id == id) f(it) else it })
    fun get(id: Long) = all().firstOrNull { it.id == id }

    // ── Settings ─────────────────────────────

    fun enabled(a: AgentId) = prefs.getBoolean("on_${a.name}", true)
    fun setEnabled(a: AgentId, on: Boolean) = prefs.edit().putBoolean("on_${a.name}", on).apply()

    /** Safe actions (to-dos, reminders, notes, titles) run without asking. Off until you turn it on. */
    fun autoApprove(a: AgentId) = prefs.getBoolean("auto_${a.name}", false)
    fun setAutoApprove(a: AgentId, on: Boolean) = prefs.edit().putBoolean("auto_${a.name}", on).apply()

    /** Once-only markers: "trip 42 planned", "birthday Asha 2026". */
    fun firstTime(key: String): Boolean {
        val k = "once_$key"
        if (prefs.getBoolean(k, false)) return false
        prefs.edit().putBoolean(k, true).apply()
        return true
    }
    fun forget(key: String) = prefs.edit().remove("once_$key").apply()
    /** Whether [firstTime] has already been used for [key], without using it. */
    fun seen(key: String) = prefs.getBoolean("once_$key", false)

    fun lastRun(name: String) = prefs.getLong("last_$name", 0L)
    fun markRun(name: String, at: Long = System.currentTimeMillis()) = prefs.edit().putLong("last_$name", at).apply()

    // ── Budget: background agents share a daily allowance of AI calls ─────────────────────────────

    fun callsToday(today: String): Int = if (prefs.getString("calls_day", "") == today) prefs.getInt("calls", 0) else 0
    fun spendCall(today: String) {
        val n = callsToday(today) + 1
        prefs.edit().putString("calls_day", today).putInt("calls", n).apply()
    }

    // ── Log ─────────────────────────────

    fun runs(): List<AgentRun> = runCatching {
        val arr = JSONArray(prefs.getString("runs", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val steps = o.optJSONArray("steps") ?: JSONArray()
            AgentRun(
                o.getLong("id"), AgentId.valueOf(o.getString("agent")), o.optString("goal"), o.getLong("at"),
                List(steps.length()) { steps.getString(it) }, o.optString("summary")
            )
        }
    }.getOrDefault(emptyList())

    fun logRun(r: AgentRun) {
        val list = (listOf(r) + runs()).take(30)
        val arr = JSONArray()
        list.forEach { x ->
            arr.put(
                JSONObject().put("id", x.id).put("agent", x.agent.name).put("goal", x.goal.take(300)).put("at", x.at)
                    .put("steps", JSONArray(x.steps.take(20).map { it.take(200) })).put("summary", x.summary.take(1500))
            )
        }
        prefs.edit().putString("runs", arr.toString()).apply()
    }

    private fun toJson(a: AgentAction) = JSONObject()
        .put("id", a.id).put("agent", a.agent.name).put("title", a.title).put("detail", a.detail).put("tool", a.tool)
        .put("args", a.args).put("status", a.status).put("at", a.createdAt).put("undo", a.undo ?: "").put("key", a.key)

    private fun fromJson(o: JSONObject): AgentAction? = runCatching {
        AgentAction(
            o.getLong("id"), AgentId.valueOf(o.getString("agent")), o.getString("title"), o.optString("detail"),
            o.optString("tool", "note"), o.optString("args", "{}"), o.optString("status", AgentAction.PENDING),
            o.optLong("at"), o.optString("undo").ifBlank { null }, o.optString("key"),
        )
    }.getOrNull()
}
