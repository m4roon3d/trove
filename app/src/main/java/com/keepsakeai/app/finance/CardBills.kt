package com.keepsakeai.app.finance

/** Telling repeated card-bill payments apart from real ones. Pure, unit-tested. */
object CardBills {
    data class Row(val id: Long, val amount: Double, val merchant: String, val at: Long)

    private fun card(merchant: String) = Regex("""XX(\d{4})""").find(merchant)?.groupValues?.get(1)

    /** Same card (or either unknown), same amount to the paisa, within [windowMs]. */
    fun samePayment(a: Double, cardA: String?, atA: Long, b: Double, cardB: String?, atB: Long, windowMs: Long = 36L * 3_600_000): Boolean =
        kotlin.math.abs(a - b) < 0.005 && (cardA == null || cardB == null || cardA == cardB) && kotlin.math.abs(atA - atB) <= windowMs

    /** Ids of rows that repeat an earlier row (rows in id order; the first of each set is kept). */
    fun repeats(rows: List<Row>): Set<Long> {
        val kept = mutableListOf<Row>()
        val extra = mutableSetOf<Long>()
        rows.sortedBy { it.id }.forEach { r ->
            if (kept.any { samePayment(it.amount, card(it.merchant), it.at, r.amount, card(r.merchant), r.at) }) extra += r.id else kept += r
        }
        return extra
    }
}
