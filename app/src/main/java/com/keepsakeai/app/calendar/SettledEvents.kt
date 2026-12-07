package com.keepsakeai.app.calendar

import com.keepsakeai.app.intents.engine.IntentMatch

/**
 * trove can read the phone calendar but not change it, so a calendar event like "Pay credit card bill" stays there
 * after you've done it. This decides when trove should stop calling it "next up": a to-do with the same subject
 * was ticked off, a matching reminder was dismissed, or a payment that settles it came through, close to its date.
 * Pure, unit-tested.
 */
object SettledEvents {
    private const val DAY = 24L * 60 * 60 * 1000

    /** One thing you finished: what it was and when (done time, or its due date when that's all we have). */
    data class Done(val text: String, val at: Long)

    /** Same subject: identical once tidied, one inside the other, or mostly the same distinctive words. */
    fun sameSubject(a: String, b: String): Boolean {
        val na = IntentMatch.norm(a)
        val nb = IntentMatch.norm(b)
        if (na.length < 3 || nb.length < 3) return false
        if (na == nb || na.contains(nb) || nb.contains(na)) return true
        val ta = IntentMatch.tokens(a)
        val tb = IntentMatch.tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val hit = (ta intersect tb).size
        return hit * 10 >= (ta union tb).size * 6
    }

    /**
     * Is [event] already taken care of? [done] are finished to-dos and dismissed reminders; [payments] are
     * (merchant, paidAt) pairs. Each must fall within a few days of the event, so last month's bill doesn't hide this one.
     */
    fun isSettled(event: CalEvent, done: List<Done>, payments: List<Pair<String, Long>>): Boolean {
        val near = (event.begin - 7 * DAY)..(event.end + DAY)
        if (done.any { it.at in near && sameSubject(event.title, it.text) }) return true
        return payments.any { (merchant, at) -> at in near && IntentMatch.settlesByPayment(event.title, event.begin, merchant, at) }
    }
}
