package com.keepsakeai.app.agent

import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.ExpenseEntity
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToLong

/**
 * After an outing with people, offers to split what you paid: each person's share becomes "owes you" money
 * (shown in Spend, nudged after two weeks), and a credit of about that amount later asks "settled?".
 */
object SplitSettle {
    /** Equal shares, you included, rounded to the rupee. */
    fun share(amount: Double, people: Int): Long = (amount / (people + 1)).roundToLong()

    /** What to offer for this outing, or null (nobody named, nothing paid, or too small to split). */
    fun offer(o: OutingJournal.Outing, spent: ExpenseEntity?): AgentAction? {
        if (spent == null || o.people.isEmpty() || spent.amount < 300) return null
        val each = share(spent.amount, o.people.size)
        val who = o.people.joinToString(", ")
        return AgentAction(
            0, AgentId.SPLIT,
            "💸 Split ₹${fmt(spent.amount.toLong())} at ${o.venue}: ₹${fmt(each)} each from $who?",
            "You paid ${spent.merchant}. Shared equally with you included; each share is tracked until it comes in.",
            tool = "split_bill",
            args = JSONObject().put("people", JSONArray(o.people)).put("each", each).put("what", "share of ${o.venue}")
                .put("memoryId", o.cards.first().id).toString(),
            key = "split:" + o.cards.minOf { it.id },
        )
    }

    fun fmt(v: Long) = String.format(Locale.ENGLISH, "%,d", v)

    /** Daily: outings in the last 4 days with people and a payment. No AI. */
    suspend fun run(app: MindSpaceApp): Int {
        val now = System.currentTimeMillis()
        val dao = app.database.dao()
        val recent = dao.getRecentMemories(300).filter { now - it.createdAt < 5 * 86_400_000L }
        val expenses = dao.observeAllExpenses().first()
        val offers = OutingJournal.outings(recent).filter { now - it.end in 3_600_000L..4 * 86_400_000L }
            .mapNotNull { offer(it, OutingJournal.spend(it, expenses)) }
        return AgentWork.propose(app, offers)
    }
}
