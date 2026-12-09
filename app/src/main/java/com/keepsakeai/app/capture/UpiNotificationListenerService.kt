package com.keepsakeai.app.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.data.local.PendingUpiTransactionEntity
import com.keepsakeai.app.data.preferences.MoneyPrefs
import com.keepsakeai.app.finance.FinanceGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Play Store-friendly live UPI detector.
 * Listens to incoming notifications from SMS apps and UPI apps (GPay, PhonePe, Paytm, Bank apps)
 * and queues detected transactions into the Preview & Approve inbox without auto-posting them.
 */
class UpiNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val supportedPackages = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.vivo.message",                       // vivo Messages
        "com.android.messaging",
        "com.oneplus.mms",
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp"                      // BHIM
    )

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (LiveOrders.appFor(pkg) == null) return
        // The live-tracking notification going away means the order or ride is over.
        if ((sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            LiveOrders.ended(this, pkg)
            com.keepsakeai.app.widget.GlanceRefresh.soon(this)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        // Food orders and rides in progress, for the widget.
        if (LiveOrders.appFor(pkg) != null) {
            val ex = sbn.notification.extras
            val ongoing = (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
            LiveOrders.parse(
                pkg, ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty(),
                System.currentTimeMillis(), ongoing
            )?.let { u ->
                val before = LiveOrders.get(this, pkg)
                LiveOrders.save(this, u)
                if (before == null || before.stage != u.stage || before.minutes != u.minutes) com.keepsakeai.app.widget.GlanceRefresh.soon(this)
            }
            return
        }
        if (pkg !in supportedPackages && !pkg.contains("bank", ignoreCase = true)) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        val app = application as? MindSpaceApp ?: return
        // A deposit being opened: no spending, but its maturity date is worth tracking.
        com.keepsakeai.app.finance.InvestmentMatcher.parseDeposit(text, "$title $pkg")?.let { d ->
            com.keepsakeai.app.finance.Deposits.remember(app, d, sbn.notification.`when`.takeIf { it > 0 } ?: System.currentTimeMillis())
            return
        }
        // The card company confirming a bill payment: tick off "Pay credit card bill" and list it as a transfer.
        UpiMessageParser.cardPaymentReceived(title, text)?.let { cp ->
            scope.launch {
                val at = sbn.notification.`when`.takeIf { it > 0 } ?: System.currentTimeMillis()
                val guard = FinanceGuard(app.database.dao(), MoneyPrefs(app))
                runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onCardBillPaid(app, cp.amount, at, cp.card) }
                val raw = text.trim().take(200)
                if (!guard.seenMessage(raw, at, exactTime = true) && !guard.isDuplicate(cp.amount, null, at, wide = true, text = raw)) {
                    guard.saveTransfer(
                        PendingUpiTransactionEntity(
                            merchant = "Credit card bill" + (cp.card?.let { " XX$it" } ?: ""), amount = cp.amount, currency = "INR",
                            suggestedCategory = "Card bill", bankOrApp = "Card · payment received", utrRef = null, rawMessage = raw,
                            receivedAt = at, type = com.keepsakeai.app.data.local.TxnType.TRANSFER
                        )
                    )
                }
            }
            return
        }
        val parsed = UpiMessageParser.parse(title, text)
        if (parsed == null) {
            // A credit is never saved, but it can reveal that a debit was a transfer between own accounts.
            val credit = UpiMessageParser.parseCredit(title, text) ?: return
            scope.launch {
                val at = System.currentTimeMillis()
                FinanceGuard(app.database.dao(), MoneyPrefs(app)).noteCredit(credit, at)
                runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onCredit(app, credit.amount, at) }
            }
            return
        }

        scope.launch {
            val dao = app.database.dao()
            val guard = FinanceGuard(dao, MoneyPrefs(app))
            val clock = System.currentTimeMillis()
            // The message's own time, not when the notification reached us: a re-posted notification keeps it.
            val own = sbn.notification.`when`.takeIf { it > 0 && it <= clock + 60_000 && clock - it < 3L * 24 * 60 * 60 * 1000 }
            val now = own ?: clock
            // The same SMS re-posted by the messaging app hours later is not a new payment (it keeps its time).
            if (guard.seenMessage(parsed.rawSnippet, now, exactTime = own != null)) return@launch
            // Same payment already saved or waiting? References, balances and timing decide; unsure ones go to review.
            val verdict = guard.verdict(parsed.amount, parsed.utrRef, now, parsed.rawSnippet, merchant = parsed.merchant, source = parsed.bankOrApp)
            if (verdict == com.keepsakeai.app.finance.DupeCheck.Verdict.SAME) {
                guard.nameGenericCopy(
                    com.keepsakeai.app.data.local.PendingUpiTransactionEntity(
                        merchant = parsed.merchant, amount = parsed.amount, currency = parsed.currency, suggestedCategory = parsed.category,
                        bankOrApp = parsed.bankOrApp, utrRef = parsed.utrRef, rawMessage = parsed.rawSnippet, receivedAt = now
                    )
                )
                return@launch
            }
            val maybe = verdict == com.keepsakeai.app.finance.DupeCheck.Verdict.MAYBE
            guard.learnAccounts(listOf(parsed.account))
            val type = guard.classify(parsed, now)

            val item = PendingUpiTransactionEntity(
                merchant = parsed.merchant,
                amount = parsed.amount,
                currency = parsed.currency,
                suggestedCategory = parsed.category,
                bankOrApp = parsed.bankOrApp + if (maybe) com.keepsakeai.app.finance.DupeCheck.MAYBE_MARK else "",
                utrRef = parsed.utrRef,
                rawMessage = parsed.rawSnippet,
                receivedAt = now,
                type = type
            )
            // Between your own accounts: file under Transfers. Anything else waits for review.
            if (!maybe && (type == com.keepsakeai.app.data.local.TxnType.TRANSFER || type == com.keepsakeai.app.data.local.TxnType.INVESTMENT)) guard.saveTransfer(item) else dao.insertPendingUpi(item)
            if (parsed.category == "Card bill") runCatching { com.keepsakeai.app.intents.engine.IntentEngine.onCardBillPaid(app, parsed.amount, now, parsed.toAccount) }
        }
    }
}
