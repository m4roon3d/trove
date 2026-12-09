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
        /** Credit card statements: amount and date due. */
        val statements: List<Pair<com.keepsakeai.app.finance.CardStatement.Statement, Long>> = emptyList(),
        /** Parcel updates from shops and couriers. */
        val deliveries: List<Deliveries.Update> = emptyList(),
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
        val statements = mutableListOf<Pair<com.keepsakeai.app.finance.CardStatement.Statement, Long>>()
        val deliveries = mutableListOf<Deliveries.Update>()
        val today = java.time.LocalDate.now()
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
                    val stmt = com.keepsakeai.app.finance.CardStatement.parse(body, today)
                    if (stmt != null) { statements.add(stmt to ts); continue }
                    val parcel = Deliveries.parse(sender, body, ts)
                    if (parcel != null) { deliveries.add(parcel); continue }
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
        return InboxScan(dedupe(results), credits, accounts, deposits, cardPayments, statements, deliveries)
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
