package com.keepsakeai.app.finance

import com.keepsakeai.app.capture.ParsedCredit
import com.keepsakeai.app.capture.ParsedUpiTransaction
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MindSpaceDao
import com.keepsakeai.app.data.local.PendingUpiTransactionEntity
import com.keepsakeai.app.data.local.ObservedCreditEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.data.preferences.MoneyPrefs

/**
 * One place that decides two things for every money event, whichever channel it came from
 * (SMS inbox, live notification, bank email, approval queue):
 *  - is it a duplicate of something already saved?
 *  - is it a transfer between the user's own accounts?
 */
class FinanceGuard(private val dao: MindSpaceDao, private val prefs: MoneyPrefs) {

    /** Remember which accounts are the user's own (every debit and credit message names one). */
    fun learnAccounts(accounts: Collection<String?>) {
        val add = accounts.filterNotNull().filter { it.isNotBlank() }.toSet()
        if (add.isNotEmpty() && !prefs.ownAccounts.containsAll(add)) prefs.ownAccounts = prefs.ownAccounts + add
    }

    /** INVESTMENT for deposits, funds and the like; TRANSFER when the debit moved money between own accounts; else EXPENSE. */
    suspend fun classify(p: ParsedUpiTransaction, at: Long): String {
        if (InvestmentMatcher.isInvestment("${p.rawSnippet} ${p.merchant}")) return TxnType.INVESTMENT
        val credits = dao.creditsSince(at - CREDIT_LOOKBACK).map { TransferMatcher.Credit(it.amount, it.utrRef, it.account, it.receivedAt) }
        val debit = TransferMatcher.Debit(p.amount, p.utrRef, p.account, p.toAccount, p.merchant, at)
        val own = prefs.ownAccounts
        val names = listOf(prefs.payeeName, prefs.upiId).filter { it.isNotBlank() }
        val transfer = TransferMatcher.isTransfer(debit, credits, own, names) || p.category == "Card bill" ||
            TransferMatcher.isKnownTransferPayee(p.merchant, prefs.transferPayees)
        return if (transfer) TxnType.TRANSFER else TxnType.EXPENSE
    }

    /**
     * Files a debit already recognised as a transfer between own accounts straight into Transfers, without sending it
     * through review. It stays visible in the Transfers card, where "not a transfer" puts it back.
     */
    suspend fun saveTransfer(item: PendingUpiTransactionEntity) {
        val invest = item.type == TxnType.INVESTMENT
        val merchant = when {
            invest -> InvestmentMatcher.label("${item.rawMessage} ${item.merchant} ${item.bankOrApp}", item.merchant)
            item.merchant.endsWith(" payment") || item.merchant == "Bank transfer" -> "Own account transfer"
            else -> item.merchant
        }
        dao.insertExpense(
            ExpenseEntity(
                merchant = merchant,
                amount = item.amount,
                currency = item.currency,
                category = item.suggestedCategory,
                notes = DupeCheck.notesFor(refOf(item), DupeCheck.balance(item.rawMessage), cleanSource(item.bankOrApp)),
                sourceMethod = cleanSource(item.bankOrApp).let { if (" · " in it) it else "UPI · $it" },
                timestamp = item.receivedAt,
                type = if (invest) TxnType.INVESTMENT else TxnType.TRANSFER
            )
        )
    }

    /** For payments with no account details to go on (bank emails, receipts): the user's own name, or a payee they marked. */
    fun typeForMerchant(merchant: String, category: String = ""): String {
        if (InvestmentMatcher.isInvestment("$merchant $category")) return TxnType.INVESTMENT
        if (TransferMatcher.isCardBill("$merchant $category")) return TxnType.TRANSFER
        val names = listOf(prefs.payeeName, prefs.upiId).filter { it.isNotBlank() }
        return if (TransferMatcher.isOwnPayee(merchant, names) || TransferMatcher.isKnownTransferPayee(merchant, prefs.transferPayees)) TxnType.TRANSFER else TxnType.EXPENSE
    }

    fun rememberTransferPayee(merchant: String) { prefs.transferPayees = prefs.transferPayees + TransferMatcher.payeeKey(merchant) }
    fun forgetTransferPayee(merchant: String) { prefs.transferPayees = prefs.transferPayees - TransferMatcher.payeeKey(merchant) }

    /**
     * Records a credit and, if a debit it pairs with is already saved or waiting for review, turns that debit
     * into a transfer. Credits that pair with nothing are simply kept for a while in case their debit shows up later.
     */
    suspend fun noteCredit(c: ParsedCredit, at: Long) {
        learnAccounts(listOf(c.account))
        val known = dao.creditsSince(at - CREDIT_LOOKBACK).any { k ->
            if (c.utrRef != null && k.utrRef != null) k.utrRef == c.utrRef
            else k.amount == c.amount && kotlin.math.abs(k.receivedAt - at) <= TransferMatcher.AMOUNT_WINDOW_MS
        }
        if (!known) dao.insertCredit(ObservedCreditEntity(amount = c.amount, utrRef = c.utrRef, account = c.account, receivedAt = at))
        dao.pruneCredits(System.currentTimeMillis() - KEEP_CREDITS)

        val from = at - TransferMatcher.AMOUNT_WINDOW_MS
        val to = at + TransferMatcher.AMOUNT_WINDOW_MS
        if (c.utrRef != null) {
            dao.markPendingTransferByUtr(c.utrRef)
            dao.markExpenseTransferByNote("UTR: ${c.utrRef}")
        }
        val anyUtr = if (c.utrRef == null) 1 else 0
        dao.markPendingTransferByAmount(c.amount, from, to, anyUtr)
        dao.markExpenseTransferByAmount(c.amount, from, to, anyUtr)
        // A debit that was waiting for review and has now been paired with this credit goes straight to Transfers.
        dao.pendingTransfers().forEach { saveTransfer(it); dao.deletePendingUpi(it) }
    }

    /** A pending item's reference: its UPI ref, or an FD/deposit/transaction number from the message. */
    fun refOf(item: PendingUpiTransactionEntity): String? = item.utrRef ?: DupeCheck.ref(item.rawMessage)

    /** The bank/app label without the "possible duplicate" mark. */
    fun cleanSource(bankOrApp: String) = bankOrApp.removeSuffix(DupeCheck.MAYBE_MARK)

    private fun routeOf(e: ExpenseEntity) = when {
        e.sourceMethod.equals("Email", true) -> DupeCheck.Route.EMAIL
        " · " in e.sourceMethod || e.sourceMethod.startsWith("UPI") -> DupeCheck.Route.MESSAGE
        else -> DupeCheck.Route.OTHER
    }

    private suspend fun savedNear(amount: Double, at: Long): List<DupeCheck.Msg> =
        dao.expensesByAmountWindow(amount, at - DupeCheck.CROSS_ROUTE_WINDOW, at + DupeCheck.CROSS_ROUTE_WINDOW).map {
            DupeCheck.Msg(
                it.amount, it.timestamp, DupeCheck.refFromNotes(it.notes), DupeCheck.balanceFromNotes(it.notes), routeOf(it),
                DupeCheck.bankOf(it.sourceMethod), DupeCheck.isGenericName(it.merchant, it.sourceMethod)
            )
        }

    private suspend fun waitingNear(amount: Double, at: Long, except: Long? = null): List<DupeCheck.Msg> =
        dao.pendingByAmountWindow(amount, at - DupeCheck.CROSS_ROUTE_WINDOW, at + DupeCheck.CROSS_ROUTE_WINDOW).filter { it.id != except }.map {
            DupeCheck.Msg(
                it.amount, it.receivedAt, refOf(it), DupeCheck.balance(it.rawMessage), DupeCheck.Route.MESSAGE,
                DupeCheck.bankOf(it.bankOrApp), DupeCheck.isGenericName(it.merchant, it.bankOrApp)
            )
        }

    /**
     * Is this payment already saved or waiting for review? SAME: skip it. MAYBE: let the user decide.
     * [text]: the message itself, for its reference and balance. [email]: it came from a bank email.
     */
    suspend fun verdict(
        amount: Double, ref: String?, at: Long, text: String = "", email: Boolean = false, includeWaiting: Boolean = true,
        exceptPending: Long? = null, merchant: String? = null, source: String? = null,
    ): DupeCheck.Verdict {
        val msg = DupeCheck.Msg(
            amount, at, ref ?: DupeCheck.ref(text), DupeCheck.balance(text),
            if (email) DupeCheck.Route.EMAIL else DupeCheck.Route.MESSAGE,
            source?.let { DupeCheck.bankOf(it) }, merchant?.let { DupeCheck.isGenericName(it, source) } ?: false
        )
        val olds = savedNear(amount, at) + if (includeWaiting) waitingNear(amount, at, exceptPending) else emptyList()
        return DupeCheck.overall(msg, olds)
    }

    /**
     * Older saved payments don't carry their message's reference or balance, so a rescan can't tell them apart
     * from a second payment of the same amount. Before judging, match each message to the payment saved at its exact
     * time (within 2 s) and copy the reference and balance onto it.
     */
    suspend fun backfill(items: List<PendingUpiTransactionEntity>) {
        items.forEach { item ->
            val ref = refOf(item)
            val bal = DupeCheck.balance(item.rawMessage)
            if (ref == null && bal == null) return@forEach
            val saved = dao.expensesByAmountWindow(item.amount, item.receivedAt - 2_000, item.receivedAt + 2_000)
                .filter { DupeCheck.balanceFromNotes(it.notes) == null && DupeCheck.refFromNotes(it.notes) == null }
                .minByOrNull { kotlin.math.abs(it.timestamp - item.receivedAt) } ?: return@forEach
            dao.setExpenseNotes(saved.id, DupeCheck.enrichNotes(saved.notes, ref, bal))
        }
    }

    /**
     * A named alert for a payment saved earlier from a generic one ("ICICI Bank payment"): give the saved one the
     * real name and category instead of adding a second.
     */
    suspend fun nameGenericCopy(item: PendingUpiTransactionEntity) {
        if (DupeCheck.isGenericName(item.merchant, item.bankOrApp)) return
        val bank = DupeCheck.bankOf(item.bankOrApp) ?: return
        val w = DupeCheck.PAIRED_ALERT_WINDOW
        val generic = dao.expensesByAmountWindow(item.amount, item.receivedAt - w, item.receivedAt + w)
            .filter { DupeCheck.isGenericName(it.merchant, it.sourceMethod) && bank.equals(DupeCheck.bankOf(it.sourceMethod), true) }
            .minByOrNull { kotlin.math.abs(it.timestamp - item.receivedAt) } ?: return
        dao.setExpenseMerchant(generic.id, item.merchant, item.suggestedCategory)
    }

    /** True if an expense for this payment is already saved. Transfers count too, so they don't come back as spending. */
    suspend fun expenseExists(amount: Double, utr: String?, at: Long, wide: Boolean = false, text: String = ""): Boolean =
        verdict(amount, utr, at, text, email = wide, includeWaiting = false) == DupeCheck.Verdict.SAME

    /** True if this exact bank message reached trove before (checked and remembered in one step). */
    fun seenMessage(body: String, at: Long, exactTime: Boolean = false): Boolean {
        val fp = MessageFingerprint.of(body) ?: return false
        return prefs.seenMessage(fp, at, exactTime)
    }

    /** True if the payment is certainly already saved or waiting in the review queue. */
    suspend fun isDuplicate(amount: Double, utr: String?, at: Long, wide: Boolean = false, text: String = ""): Boolean =
        verdict(amount, utr, at, text, email = wide) == DupeCheck.Verdict.SAME

    companion object {
        const val SAME_PAYMENT_WINDOW = 5 * 60_000L
        private const val DAY = 24L * 60 * 60 * 1000
        private const val CREDIT_LOOKBACK = 30 * 60_000L
        private const val KEEP_CREDITS = 45 * DAY
    }
}
