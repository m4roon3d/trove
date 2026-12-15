package com.keepsakeai.app.agent

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.app.expiry.Expiries
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Before something important ends (passport, licence, insurance, PUC, visa…), looks up how to renew it in India:
 * steps, documents, fees, the official site and how long it takes, and proposes a to-do to start in time.
 */
object Renewals {
    data class Kind(val name: String, val leadDays: Int, val hint: String)

    private val kinds = listOf(
        Regex("(?i)passport") to Kind("passport", 180, "Passport Seva (passportindia.gov.in), Tatkaal vs normal, police verification, appointment wait times"),
        Regex("(?i)visa") to Kind("visa", 90, "the embassy or VFS site for that country"),
        Regex("(?i)driving licen[cs]e|\\bDL\\b") to Kind("driving licence", 60, "Parivahan Sarathi (sarathi.parivahan.gov.in) and the RTO"),
        Regex("(?i)\\bRC\\b|registration certificate") to Kind("vehicle registration", 60, "Parivahan Vahan and the RTO"),
        Regex("(?i)\\bPUC\\b|pollution") to Kind("PUC certificate", 10, "a nearby PUC centre; cost and what's checked"),
        Regex("(?i)(car|bike|two.?wheeler|vehicle|motor).{0,20}insurance|insurance.{0,20}(car|bike|vehicle|motor)") to
            Kind("vehicle insurance", 30, "comparing renewal quotes, no-claim bonus, and the insurer's renewal page"),
        Regex("(?i)(health|medical|mediclaim|term|life).{0,20}(insurance|policy|cover)|insurance|policy") to
            Kind("insurance policy", 30, "the insurer's renewal page, grace period, and whether to port"),
        Regex("(?i)aadhaar|pan card|voter") to Kind("ID document", 30, "the official UIDAI / NSDL / NVSP site"),
        Regex("(?i)membership|subscription|gym") to Kind("membership", 10, "the renewal price and any cheaper plan"),
        Regex("(?i)warranty|guarantee") to Kind("warranty", 14, "checking it for faults and how to raise a claim before it ends"),
    )

    /** What it is and how early to start, or null for things not worth a renewal guide. */
    fun kindOf(title: String): Kind? = kinds.firstOrNull { it.first.containsMatchIn(title) }?.second

    /** Expiries that are inside their lead time and still ahead (or ended in the last week). */
    fun due(reminders: List<KeepReminder>, now: Long): List<Pair<KeepReminder, Kind>> =
        Expiries.list(reminders, now).mapNotNull { r ->
            val k = kindOf(r.title) ?: return@mapNotNull null
            val left = Expiries.daysLeft(r, now)
            if (left in -7..k.leadDays) r to k else null
        }

    fun prompt(r: KeepReminder, k: Kind, left: Int): String {
        val end = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(r.atMillis)
        return "The user's \"${r.title}\" (a ${k.name}) " + (if (left >= 0) "ends on $end, in $left days." else "ended on $end.") +
            (r.memoryId.takeIf { it > 0 }?.let { " The card is #$it: read it for details." } ?: "") +
            " Using web_search, find how to renew it in India now: the steps, documents to keep ready, fees, the official site, and how long it " +
            "usually takes (look at ${k.hint}). Save ONE note with save_note titled \"Renew ${r.title.take(60)}: how to\" in collection Admin, " +
            "short and practical, official links only. Then propose one to-do \"Start renewing ${r.title.take(60)}\" with a due date that leaves " +
            "enough time before the end date. Don't propose anything else."
    }

    /** Daily: at most 2 guides a run, each expiry once. */
    suspend fun run(app: MindSpaceApp, enough: (Int) -> Boolean) {
        val inbox = AgentInbox(app)
        val now = System.currentTimeMillis()
        due(ReminderStore(app).all(), now).filter { !inbox.seen("renew:${it.first.id}") }.take(2).forEach { (r, k) ->
            if (!enough(6) || !inbox.firstTime("renew:${r.id}")) return@forEach
            AgentRunner.run(app, AgentId.RENEW, prompt(r, k, Expiries.daysLeft(r, now)), maxSteps = 6, keyPrefix = "renew:${r.id}")
        }
    }
}
