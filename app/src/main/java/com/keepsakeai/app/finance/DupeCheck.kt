package com.keepsakeai.app.finance

import java.math.BigDecimal
import kotlin.math.abs

/**
 * Is this money message the same event as one already saved? Pure and unit-tested.
 *
 * Two real payments of the same amount (two ₹10,00,000 FDs booked minutes apart) must never collapse into one,
 * while the same payment arriving as an SMS *and* an email, or a bank re-sending an alert, should.
 *  1. Both have a reference (UTR, FD/deposit number, transaction id): same reference = same event, else different.
 *  2. Different routes (bank message vs email vs typed in) within a day: the same event.
 *  3. Same route: only within a few minutes. If both show the available balance, a different balance means
 *     a different event. With nothing to tell them apart it's a "maybe", and the user decides.
 */
object DupeCheck {
    enum class Verdict { NEW, SAME, MAYBE }
    enum class Route { MESSAGE, EMAIL, OTHER }

    /**
     * [bank]: the bank that sent it ("ICICI Bank"). [generic]: the alert names no merchant ("ICICI Bank payment",
     * "Card payment"), as banks' account-debit alerts often don't.
     */
    data class Msg(
        val amount: Double, val at: Long, val ref: String?, val balance: String?, val route: Route,
        val bank: String? = null, val generic: Boolean = false,
    )

    /** A bank often sends a named card alert and a generic account alert for one payment, hours apart. */
    const val PAIRED_ALERT_WINDOW = 12L * 60 * 60 * 1000

    /** "ICICI Bank payment", "Card payment": the parser's name for a debit whose merchant the SMS didn't give. */
    fun isGenericName(merchant: String, source: String? = null): Boolean =
        merchant == "Card payment" ||
            (source != null && bankOf(source)?.let { merchant.equals("$it payment", true) } == true) ||
            (merchant.endsWith(" payment") && merchant.split(" ").size <= 4 && merchant.contains("Bank"))

    /** "Card · ICICI Bank" -> "ICICI Bank". */
    fun bankOf(source: String): String? = source.removeSuffix(MAYBE_MARK).substringAfterLast(" · ", "").trim().ifBlank { null }

    const val SAME_ROUTE_WINDOW = 3 * 60_000L
    /** One message read twice (a rescan, or notification and inbox) lands within a minute of itself. */
    const val SAME_MOMENT = 60_000L
    const val CROSS_ROUTE_WINDOW = 24L * 60 * 60 * 1000

    fun judge(new: Msg, old: Msg): Verdict {
        if (Math.round(new.amount * 100) != Math.round(old.amount * 100)) return Verdict.NEW
        if (new.ref != null && old.ref != null) return if (new.ref.equals(old.ref, true)) Verdict.SAME else Verdict.NEW
        val gap = abs(new.at - old.at)
        // One named alert and one generic alert from the same bank for the same amount: one payment. (Their
        // balances can't be compared: a card alert shows the card limit, an account alert the account balance.)
        if (new.route == Route.MESSAGE && old.route == Route.MESSAGE && new.generic != old.generic &&
            new.bank != null && new.bank.equals(old.bank, true) && gap <= PAIRED_ALERT_WINDOW
        ) return Verdict.SAME
        if (new.route != old.route) return if (gap <= CROSS_ROUTE_WINDOW) Verdict.SAME else Verdict.NEW
        if (gap > SAME_ROUTE_WINDOW) return Verdict.NEW
        if (new.balance != null && old.balance != null) return if (new.balance == old.balance) Verdict.SAME else Verdict.NEW
        if (gap <= SAME_MOMENT) return Verdict.SAME
        return Verdict.MAYBE
    }

    fun overall(new: Msg, olds: List<Msg>): Verdict {
        val v = olds.map { judge(new, it) }
        return when {
            Verdict.SAME in v -> Verdict.SAME
            Verdict.MAYBE in v -> Verdict.MAYBE
            else -> Verdict.NEW
        }
    }

    // --- reading references and balances out of bank messages ---

    private val utr = Regex(
        """(?:utr|rrn|upi\s*ref(?:\s*no)?|ref(?:erence)?(?:\s*no)?|upi|txn\s*id|transaction\s*id)[\s.:#-]*(?:no[\s.:#-]*)?([0-9]{10,16})""",
        RegexOption.IGNORE_CASE
    )
    private val deposit = Regex(
        """\b(?:fd|td|rd|term\s+deposit|fixed\s+deposit|recurring\s+deposit|deposit)\b[^.;\n]{0,25}?\b(?:a/c|ac|acct|account|no|number|#)\.?[\s:#-]*(?:no\.?[\s:#-]*)?(?:x+|\*+)?([0-9]{3,20})""",
        RegexOption.IGNORE_CASE
    )
    private val txn = Regex("""\b(?:txn|transaction|ref(?:erence)?)\s*(?:no|id|#)?\.?[\s:#-]*([A-Z0-9]*[0-9][A-Z0-9]{5,23})\b""", RegexOption.IGNORE_CASE)
    private val bal = Regex(
        """\b(?:avl|avbl|avail|available|clear|closing)\.?\s*(?:bal(?:ance)?|limit|lmt)\.?\s*(?:is)?\s*[:.-]?\s*(?:inr|rs\.?|₹)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    /** A reference that names this one transaction: a UTR, an FD or deposit number, or a transaction id. */
    fun ref(text: String): String? =
        (utr.find(text) ?: deposit.find(text) ?: txn.find(text))?.groupValues?.get(1)?.uppercase()

    /** The available balance after the transaction, as a plain number ("1250000.5"), if the message shows it. */
    fun balance(text: String): String? = bal.find(text)?.groupValues?.get(1)?.replace(",", "")?.let { n ->
        runCatching { BigDecimal(n).stripTrailingZeros().toPlainString() }.getOrNull()
    }

    // --- how saved payments carry their reference and balance ---

    private val noteRef = Regex("""^UTR: ([^ ·]+)""")
    private val noteBal = Regex("""Bal: ([0-9.]+)""")

    fun notesFor(ref: String?, balance: String?, fallback: String): String =
        (ref?.let { "UTR: $it" } ?: fallback) + (balance?.let { " · Bal: $it" } ?: "")

    fun refFromNotes(notes: String): String? = noteRef.find(notes)?.groupValues?.get(1)

    /** Adds a reference and balance to notes saved before they were kept (older payments). */
    fun enrichNotes(notes: String, ref: String?, balance: String?): String {
        var n = notes
        if (ref != null && refFromNotes(n) == null) n = "UTR: $ref" + if (n.isBlank()) "" else " · $n"
        if (balance != null && balanceFromNotes(n) == null) n = "$n · Bal: $balance"
        return n
    }
    fun balanceFromNotes(notes: String): String? = noteBal.find(notes)?.groupValues?.get(1)

    /** Marks a review item that might be a copy of something saved; you choose to keep both or drop it. */
    const val MAYBE_MARK = " · possible duplicate"
}
