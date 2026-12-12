package com.keepsakeai.app.intents.engine

import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.intents.engine.IntentKinds.Nudge
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.temporal.IsoFields

/**
 * One place that decides when an open intent deserves a nudge, from the nudge styles each kind declares.
 *
 * Styles timed here: WEEKEND (Sat/Sun late morning), WEEKLY (Monday morning check-in on habits, goals, courses,
 * budgets), CALENDAR (a free evening on a weekday). Styles tied to an outside event stay with their trigger:
 * BEFORE_DUE (the intent's reminder), NEARBY (geofences), RELEASE (release reminders), MORNING_OF (trip day).
 *
 * Rules: no more than 2 router nudges a day, none 10pm–8am, each intent at most once a fortnight,
 * snoozed intents skipped, and each slot (this weekend, this week, tonight) used once.
 */
object NudgeRouter {
    data class Planned(val style: Nudge, val slot: String, val intents: List<IntentEntity>)

    const val DAILY_CAP = 2
    private const val COOLDOWN_MS = 14L * 86_400_000L

    private val weekendKinds = listOf("watch", "try_place", "read", "listen", "cook", "photograph", "visit", "learn")
    private val eveningKinds = listOf("call", "meet", "watch", "cook", "thank", "reply")

    fun quiet(t: LocalDateTime) = t.hour >= 22 || t.hour < 8

    private fun weekKey(t: LocalDateTime) = "${t.get(IsoFields.WEEK_BASED_YEAR)}w${t.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}"

    private fun styles(i: IntentEntity) = IntentKinds.of(i.kind)?.nudges.orEmpty()

    private fun ready(i: IntentEntity, nowMs: Long) =
        i.status == "open" && (i.snoozeUntil ?: 0L) <= nowMs && nowMs - (i.lastNudgedAt ?: 0L) >= COOLDOWN_MS

    /** What to send now. [usedSlots] are slots already sent; [sentToday] counts router nudges today. */
    fun plan(
        open: List<IntentEntity>, now: LocalDateTime, nowMs: Long, eveningFree: Boolean,
        usedSlots: Set<String>, sentToday: Int,
    ): List<Planned> {
        if (quiet(now) || sentToday >= DAILY_CAP) return emptyList()
        val candidates = open.filter { ready(it, nowMs) }
        val out = mutableListOf<Planned>()
        val day = now.dayOfWeek
        val week = weekKey(now)

        // Monday morning: one check-in covering ongoing things (habits, goals, courses, budgets).
        if (day == DayOfWeek.MONDAY && now.hour in 8..11) {
            val slot = "weekly:$week"
            val list = candidates.filter { Nudge.WEEKLY in styles(it) }.sortedBy { it.lastNudgedAt ?: 0L }.take(4)
            if (slot !in usedSlots && list.isNotEmpty()) out += Planned(Nudge.WEEKLY, slot, list)
        }

        // Weekend late morning: two things from the "some day" list, longest-waiting first.
        if ((day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) && now.hour in 9..12) {
            val slot = "weekend:$week"
            val list = candidates.filter { Nudge.WEEKEND in styles(it) || (it.kind in weekendKinds && styles(it).isEmpty()) }
                .sortedWith(compareBy<IntentEntity> { it.lastNudgedAt ?: 0L }.thenBy { it.createdAt })
                .distinctBy { it.kind }.take(2)
            if (slot !in usedSlots && list.isNotEmpty()) out += Planned(Nudge.WEEKEND, slot, list)
        }

        // A free weekday evening (nothing on the calendar 6–10pm): one person to reach or one thing to enjoy.
        if (day.value in 1..5 && now.hour in 16..19 && eveningFree) {
            val slot = "evening:${now.toLocalDate()}"
            val pick = candidates.filter { Nudge.CALENDAR in styles(it) || it.kind in eveningKinds }
                .sortedWith(compareBy<IntentEntity> { eveningKinds.indexOf(it.kind).let { k -> if (k < 0) 99 else k } }.thenBy { it.lastNudgedAt ?: 0L })
                .firstOrNull()
            if (slot !in usedSlots && pick != null) out += Planned(Nudge.CALENDAR, slot, listOf(pick))
        }
        return out.take(DAILY_CAP - sentToday)
    }

    // ── Words ───────────────────────────────────────────────────

    private fun line(i: IntentEntity): String {
        val k = IntentKinds.of(i.kind)?.label ?: i.kind
        val progress = IntentMatch.params(i).optString("progress").takeIf { it.isNotBlank() }
        return "$k: ${i.subject}" + (i.person?.let { " (with $it)" } ?: "") + (i.place?.let { " — $it" } ?: "") + (progress?.let { " [$it]" } ?: "")
    }

    /** Plain wording when there's no AI: title and text. */
    fun template(p: Planned): Pair<String, String> = when (p.style) {
        Nudge.WEEKLY -> "New week, quick check-in" to p.intents.joinToString(" · ") { it.subject + (IntentMatch.params(it).optString("progress").takeIf { s -> s.isNotBlank() }?.let { s -> " ($s)" } ?: "") }
        Nudge.WEEKEND -> "For the weekend" to p.intents.joinToString(" · ") { (IntentKinds.of(it.kind)?.label?.replaceFirstChar { c -> c.uppercase() } ?: "") + " " + it.subject }
        else -> p.intents.first().let { i ->
            when (i.kind) {
                "call" -> "Free evening: call ${i.person ?: i.subject}?" to "Nothing on your calendar tonight."
                "meet" -> "Free evening: meet ${i.person ?: i.subject}?" to "Nothing on your calendar tonight."
                else -> "Free evening" to "Nothing on your calendar tonight. ${IntentKinds.of(i.kind)?.label?.replaceFirstChar { c -> c.uppercase() } ?: ""} ${i.subject}?"
            }
        }
    }

    /** Asks the AI to write all of today's nudges at once, as JSON. */
    fun prompt(plans: List<Planned>, now: LocalDateTime): String = """
        It is ${now.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }} ${now.toLocalDate()}, ${now.hour}:00 in India.
        Write a phone notification for each item below for the user of a personal memory app. Each has a short title
        (max 45 characters) and a text (max 110 characters): warm, specific and useful, no emoji spam, no exclamation marks.
        Use Google Search where it helps (where a film streams now, if a place is open today). Never invent facts.
        Return ONLY JSON: {"n":[{"title":..., "text":...}, ...]} in the same order.
        ${plans.mapIndexed { idx, p ->
            "${idx + 1}. " + when (p.style) {
                Nudge.WEEKLY -> "Monday check-in on their ongoing goals: "
                Nudge.WEEKEND -> "Weekend idea from their own list: "
                else -> "They have a free evening tonight; suggest this from their list: "
            } + p.intents.joinToString("; ") { line(it) }
        }.joinToString("\n")}
    """.trimIndent()

    /** Reads the AI's wording; null entries fall back to the template. */
    fun parse(answer: String, count: Int): List<Pair<String, String>?> {
        val words = runCatching {
            val o = org.json.JSONObject(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
            val a = o.getJSONArray("n")
            List(a.length()) { a.getJSONObject(it) }.map { j ->
                val t = j.optString("title").trim().take(60)
                val x = j.optString("text").trim().take(160)
                if (t.isBlank() || x.isBlank()) null else t to x
            }
        }.getOrDefault(emptyList())
        return List(count) { words.getOrNull(it) }
    }
}
