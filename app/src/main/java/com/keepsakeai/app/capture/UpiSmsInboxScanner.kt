package com.keepsakeai.app.capture

import android.content.Context
import android.provider.Telephony
import com.keepsakeai.app.data.local.PendingUpiTransactionEntity

/**
 * Replays the SMS inbox (READ_SMS) so past UPI and bank debits can be imported.
 * Scans recent inbox messages and returns parsed UPI transactions for Preview & Approve.
 */
object UpiSmsInboxScanner {

    /** A debit ready for the review queue, with what the parser read from it (accounts, payee) for transfer checks. */
    data class ScannedDebit(val item: PendingUpiTransactionEntity, val parsed: ParsedUpiTransaction)

    /** Debits to review, plus the credit messages seen (used to spot transfers between own accounts). */
    data class InboxScan(
        val debits: List<ScannedDebit>,
        val credits: List<Pair<ParsedCredit, Long>>,
        val accounts: List<String>,
        val deposits: List<Pair<com.keepsakeai.app.finance.InvestmentMatcher.Deposit, Long>> = emptyList(),
        /** Card bills paid: the card company's "payment received" messages (raw text kept for de-duplication). */
        val cardPayments: List<CardPaymentSeen> = emptyList(),
    )

    data class CardPaymentSeen(val payment: UpiMessageParser.CardPayment, val at: Long, val raw: String)

    /** Reads inbox SMS from the last [days] days (newest first) and parses UPI/bank debits. Call off the main thread. */
    fun scanRecentInbox(context: Context, days: Int = 30, maxMessages: Int = 5000): List<PendingUpiTransactionEntity> =
        scanInbox(context, days, maxMessages).debits.map { it.item }

    fun scanInbox(context: Context, days: Int = 30, maxMessages: Int = 5000): InboxScan {
        val since = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        val results = mutableListOf<ScannedDebit>()
        val credits = mutableListOf<Pair<ParsedCredit, Long>>()
        val accounts = mutableListOf<String>()
        val deposits = mutableListOf<Pair<com.keepsakeai.app.finance.InvestmentMatcher.Deposit, Long>>()
        val cardPayments = mutableListOf<CardPaymentSeen>()
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(since.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                var count = 0
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext() && count < maxMessages) {
                    count++
                    val sender = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val ts = if (dateIdx >= 0) cursor.getLong(dateIdx) else System.currentTimeMillis()
                    // Banks and UPI apps send from short codes (e.g. AX-ICICIT); skip personal numbers.
                    if (Regex("""^\+?[0-9 ()-]{7,}$""").matches(sender.trim())) continue
                    val deposit = com.keepsakeai.app.finance.InvestmentMatcher.parseDeposit(body, sender)
                    if (deposit != null) { deposits.add(deposit to ts); continue }
                    val cardPaid = UpiMessageParser.cardPaymentReceived(sender, body)
                    if (cardPaid != null) { cardPayments.add(CardPaymentSeen(cardPaid, ts, body.trim().take(200))); continue }
                    val parsed = UpiMessageParser.parse(sender, body)
                    if (parsed == null) {
                        UpiMessageParser.parseCredit(sender, body)?.let { credit ->
                            credits.add(credit to ts)
                            credit.account?.let(accounts::add)
                        }
                        continue
                    }
                    parsed.account?.let(accounts::add)
                    results.add(
                        ScannedDebit(
                            PendingUpiTransactionEntity(
                                merchant = parsed.merchant,
                                amount = parsed.amount,
                                currency = parsed.currency,
                                suggestedCategory = parsed.category,
                                bankOrApp = parsed.bankOrApp,
                                utrRef = parsed.utrRef,
                                rawMessage = parsed.rawSnippet,
                                receivedAt = ts
                            ),
                            parsed
                        )
                    )
                }
            }
        }
        return InboxScan(dedupe(results), credits, accounts, deposits, cardPayments)
    }

    /** One message and how trove read it, for "check messages". */
    data class Seen(val at: Long, val sender: String, val text: String, val verdict: String)

    /**
     * Every SMS from the last [days] days and what trove made of it, for finding out why a payment was missed.
     * Returns null when the inbox can't be read at all (no permission, or the phone refused the query).
     */
    fun diagnose(context: Context, days: Int = 4): List<Seen>? {
        val since = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        val out = mutableListOf<Seen>()
        val ok = runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < 300) {
                    val sender = c.getString(0).orEmpty()
                    val body = c.getString(1).orEmpty()
                    val ts = c.getLong(2)
                    val verdict = when {
                        Regex("""^\+?[0-9 ()-]{7,}$""").matches(sender.trim()) -> "skipped: from a personal number"
                        com.keepsakeai.app.finance.InvestmentMatcher.parseDeposit(body, sender) != null -> "deposit opened"
                        else -> UpiMessageParser.cardPaymentReceived(sender, body)?.let { "card bill paid (card company's message): ₹${it.amount}" + (it.card?.let { c -> " to card $c" } ?: "") }
                            ?: UpiMessageParser.parse(sender, body)?.let { p ->
                                (if (p.category == "Card bill") "card bill paid: " else "payment: ") + "₹${p.amount} to ${p.merchant}" + (p.account?.let { " from $it" } ?: "")
                            }
                            ?: UpiMessageParser.parseCredit(sender, body)?.let { "money in: ₹${it.amount}" }
                            ?: "not a payment"
                    }
                    out += Seen(ts, sender, body.replace(Regex("\\s+"), " ").take(160), verdict)
                }
            } != null
        }.getOrDefault(false)
        return if (ok) out else null
    }

    /**
     * Phones often keep the same SMS twice (dual SIM, RCS, OEM backups) and banks
     * sometimes send a debit alert twice. Collapse by UPI ref, else by same amount
     * within five minutes.
     */
    /**
     * A second copy of one SMS (dual SIM, backups): same text, or the same reference, or the same balance, within
     * minutes. Two real debits of the same amount differ in reference or balance and are both kept.
     */
    private fun sameCopy(a: PendingUpiTransactionEntity, b: PendingUpiTransactionEntity): Boolean {
        if (a.amount != b.amount || kotlin.math.abs(a.receivedAt - b.receivedAt) > com.keepsakeai.app.finance.DupeCheck.SAME_ROUTE_WINDOW) return false
        if (com.keepsakeai.app.finance.MessageFingerprint.of(a.rawMessage) == com.keepsakeai.app.finance.MessageFingerprint.of(b.rawMessage)) return true
        val ra = com.keepsakeai.app.finance.DupeCheck.ref(a.rawMessage)
        val rb = com.keepsakeai.app.finance.DupeCheck.ref(b.rawMessage)
        if (ra != null && rb != null) return ra == rb
        val ba = com.keepsakeai.app.finance.DupeCheck.balance(a.rawMessage)
        val bb = com.keepsakeai.app.finance.DupeCheck.balance(b.rawMessage)
        return ba != null && ba == bb
    }

    private fun dedupe(items: List<ScannedDebit>): List<ScannedDebit> {
        val out = mutableListOf<ScannedDebit>()
        val refs = HashSet<String>()
        for (it in items) {
            val ref = it.item.utrRef
            if (ref != null) {
                if (!refs.add(ref)) continue
            } else if (out.any { o -> o.item.utrRef == null && sameCopy(o.item, it.item) }) {
                continue
            }
            out.add(it)
        }
        return out
    }
}
