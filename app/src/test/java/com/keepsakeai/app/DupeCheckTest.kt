package com.keepsakeai.app

import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.finance.DupeCheck
import com.keepsakeai.app.finance.DupeCheck.Route
import com.keepsakeai.app.finance.DupeCheck.Verdict
import com.keepsakeai.app.finance.DuplicateFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DupeCheckTest {
    private val t = 1_764_400_000_000L
    private val min = 60_000L
    private fun msg(at: Long, ref: String? = null, bal: String? = null, route: Route = Route.MESSAGE, amount: Double = 1_000_000.0) =
        DupeCheck.Msg(amount, at, ref, bal, route)

    private val fd1 = "ICICI Bank Acct XX123 debited for Rs 10,00,000.00 on 29-Nov-26; MB-TD Created. Avl Bal Rs 32,45,120.50"
    private val fd2 = "ICICI Bank Acct XX123 debited for Rs 10,00,000.00 on 29-Nov-26; MB-TD Created. Avl Bal Rs 22,45,120.50"

    @Test fun twoFdsOfTheSameAmountMinutesApartAreBothKept() {
        val a = msg(t, bal = DupeCheck.balance(fd1))
        val b = msg(t + 2 * min, bal = DupeCheck.balance(fd2))
        assertEquals(Verdict.NEW, DupeCheck.judge(b, a))
    }

    @Test fun sameAlertSentTwiceIsOne() =
        assertEquals(Verdict.SAME, DupeCheck.judge(msg(t + min, bal = "3245120.5"), msg(t, bal = "3245120.5")))

    @Test fun differentReferencesAreDifferentEvenAtTheSameMinute() =
        assertEquals(Verdict.NEW, DupeCheck.judge(msg(t, ref = "FD1234"), msg(t, ref = "FD5678")))

    @Test fun sameReferenceIsSameWhateverTheRoute() =
        assertEquals(Verdict.SAME, DupeCheck.judge(msg(t + 5 * 60 * min, ref = "412345678901", route = Route.EMAIL), msg(t, ref = "412345678901")))

    @Test fun smsAndEmailOfOnePaymentAreOne() =
        assertEquals(Verdict.SAME, DupeCheck.judge(msg(t + 3 * 60 * min, route = Route.EMAIL), msg(t)))

    @Test fun twoEmailsHoursApartAreTwo() =
        assertEquals(Verdict.NEW, DupeCheck.judge(msg(t + 2 * 60 * min, route = Route.EMAIL), msg(t, route = Route.EMAIL)))

    @Test fun nothingToTellApartIsAMaybe() =
        assertEquals(Verdict.MAYBE, DupeCheck.judge(msg(t + 2 * min), msg(t)))

    @Test fun overallPrefersSureAnswers() {
        assertEquals(Verdict.SAME, DupeCheck.overall(msg(t, ref = "A1"), listOf(msg(t), msg(t, ref = "A1"))))
        assertEquals(Verdict.MAYBE, DupeCheck.overall(msg(t), listOf(msg(t + 10 * 60 * min), msg(t + 2 * min))))
        assertEquals(Verdict.NEW, DupeCheck.overall(msg(t), emptyList()))
    }

    @Test fun readsReferencesAndBalances() {
        assertEquals("3245120.5", DupeCheck.balance(fd1))
        assertEquals("98765432", DupeCheck.ref("Your Fixed Deposit No. 98765432 has been opened for Rs 10,00,000"))
        assertEquals("4321", DupeCheck.ref("Rs 5,00,000 debited for TD a/c XX4321 on 28-Nov"))
        assertEquals("412345678901", DupeCheck.ref("Paid Rs 450 to Swiggy UPI Ref No 412345678901"))
        assertNull(DupeCheck.ref("Rs 10,00,000 debited from your account"))
        assertEquals("1500", DupeCheck.balance("Avbl Bal: INR 1,500.00"))
    }

    @Test fun notesCarryRefAndBalance() {
        val n = DupeCheck.notesFor("FD1234", "3245120.5", "NetBanking · ICICI Bank")
        assertEquals("UTR: FD1234 · Bal: 3245120.5", n)
        assertEquals("FD1234", DupeCheck.refFromNotes(n))
        assertEquals("3245120.5", DupeCheck.balanceFromNotes(n))
        assertEquals("NetBanking · ICICI Bank · Bal: 1", DupeCheck.notesFor(null, "1", "NetBanking · ICICI Bank"))
    }

    @Test fun tidyUpKeepsTwoFdsWithDifferentBalances() {
        fun fd(id: Long, at: Long, bal: String) = ExpenseEntity(
            id = id, merchant = "Fixed deposit · ICICI Bank", amount = 1_000_000.0, category = "Investments",
            notes = "NetBanking · ICICI Bank · Bal: $bal", sourceMethod = "NetBanking · ICICI Bank", timestamp = at, type = TxnType.INVESTMENT
        )
        assertTrue(DuplicateFinder.find(listOf(fd(1, t, "3245120.5"), fd(2, t + 2 * min, "2245120.5"))).isEmpty())
        assertEquals(1, DuplicateFinder.find(listOf(fd(1, t, "3245120.5"), fd(2, t + min, "3245120.5"))).size)
    }

    // What happened on 30 Nov: a rescan met spends saved before references and balances were kept.
    @Test fun rescanningASpendSavedEarlierIsTheSamePayment() =
        assertEquals(Verdict.SAME, DupeCheck.judge(msg(t, bal = "3245120.5", amount = 450.0), msg(t, amount = 450.0)))

    @Test fun olderFdWithoutBalanceAndANewOneMinutesApartAskYou() =
        assertEquals(Verdict.MAYBE, DupeCheck.judge(msg(t + 2 * min, bal = "2245120.5"), msg(t)))

    @Test fun enrichingOlderNotes() {
        assertEquals("NetBanking · ICICI Bank · Bal: 3245120.5", DupeCheck.enrichNotes("NetBanking · ICICI Bank", null, "3245120.5"))
        assertEquals("UTR: FD12 · NetBanking · Bal: 1", DupeCheck.enrichNotes("NetBanking", "FD12", "1"))
        assertEquals("UTR: 4123 · Bal: 9", DupeCheck.enrichNotes("UTR: 4123 · Bal: 9", "999", "5"))
    }

    @Test fun tidyUpKeepsAnOlderFdAndANewOneMinutesApart() {
        fun fd(id: Long, at: Long, notes: String) = ExpenseEntity(
            id = id, merchant = "Fixed deposit · ICICI Bank", amount = 1_000_000.0, category = "Investments",
            notes = notes, sourceMethod = "NetBanking · ICICI Bank", timestamp = at, type = TxnType.INVESTMENT
        )
        // One saved before balances were kept, one with its balance: not enough to call them copies.
        assertTrue(DuplicateFinder.find(listOf(fd(1, t, "NetBanking · ICICI Bank"), fd(2, t + 2 * min, "NetBanking · ICICI Bank · Bal: 2245120.5"))).isEmpty())
        // The same spend kept twice at the same moment ("Keep both" on a rescan) is a copy.
        assertEquals(1, DuplicateFinder.find(listOf(fd(1, t, "x"), fd(2, t, "x · Bal: 5"))).size)
    }

    // 27 Nov: one ₹299 YouTube payment as a named card alert and a generic "ICICI Bank payment" account alert.
    @Test fun namedCardAlertAndGenericBankAlertAreOnePayment() {
        val card = DupeCheck.Msg(299.0, t, null, "152340", Route.MESSAGE, "ICICI Bank", generic = false)
        val bank = DupeCheck.Msg(299.0, t + 3 * 60 * min, null, "88000", Route.MESSAGE, "ICICI Bank", generic = true)
        assertEquals(Verdict.SAME, DupeCheck.judge(bank, card))
        // Different banks, or two named ones, stay apart.
        assertEquals(Verdict.NEW, DupeCheck.judge(bank.copy(bank = "HDFC Bank"), card))
        assertEquals(Verdict.NEW, DupeCheck.judge(bank.copy(generic = false), card))
    }

    @Test fun genericNames() {
        assertTrue(DupeCheck.isGenericName("ICICI Bank payment"))
        assertTrue(DupeCheck.isGenericName("Card payment"))
        assertTrue(DupeCheck.isGenericName("SBI payment", "Bank · SBI"))
        assertTrue(!DupeCheck.isGenericName("YouTube"))
        assertTrue(!DupeCheck.isGenericName("Fixed deposit · ICICI Bank"))
        assertEquals("ICICI Bank", DupeCheck.bankOf("Card · ICICI Bank"))
    }

    @Test fun tidyUpMergesTheYoutubePairKeepingTheName() {
        fun e(id: Long, merchant: String, src: String, at: Long) =
            ExpenseEntity(id = id, merchant = merchant, amount = 299.0, category = "Entertainment", notes = src, sourceMethod = src, timestamp = at)
        val d = DuplicateFinder.find(listOf(e(1, "ICICI Bank payment", "Bank · ICICI Bank", t), e(2, "YouTube", "Card · ICICI Bank", t + 2 * 60 * min)))
        assertEquals(1, d.size)
        assertEquals("YouTube", d[0].keep.merchant)
    }
}
