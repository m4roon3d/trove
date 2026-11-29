package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.ExpenseEntity
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.local.TxnType
import com.keepsakeai.app.ui.screens.worthAnEcho
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnThisDayTest {
    private val t = 1_700_000_000_000L
    private fun mem(title: String, source: CaptureSource, collection: String) =
        MemoryEntity(title = title, rawContent = "", aiSummary = "", collectionName = collection, source = source, createdAt = t)
    private fun spend(amount: Double, type: String = TxnType.EXPENSE) = ExpenseEntity(merchant = "x", amount = amount, category = "Shopping", timestamp = t, type = type)

    @Test
    fun smallUpiPaymentIsLeftOut() =
        assertFalse(worthAnEcho(mem("Tea stall — INR 20.0", CaptureSource.UPI_MESSAGE, "Receipts"), listOf(spend(20.0))))

    @Test
    fun bigPurchaseStays() =
        assertTrue(worthAnEcho(mem("Apple Store — INR 129900.0", CaptureSource.UPI_MESSAGE, "Receipts"), listOf(spend(129900.0))))

    @Test
    fun amountFromTitleWhenNoExpenseMatches() {
        assertTrue(worthAnEcho(mem("Croma order ₹54,999", CaptureSource.EMAIL, "Receipts"), emptyList()))
        assertFalse(worthAnEcho(mem("Swiggy order ₹349", CaptureSource.EMAIL, "Receipts"), emptyList()))
    }

    @Test
    fun receiptScreenshotsFollowTheSameRule() =
        assertFalse(worthAnEcho(mem("Bill", CaptureSource.SCREENSHOT_OCR, "Receipts"), listOf(spend(450.0))))

    @Test
    fun notesTripsAndTicketsAlwaysStay() {
        assertTrue(worthAnEcho(mem("Idea for the app", CaptureSource.TEXT_NOTE, "Ideas"), emptyList()))
        assertTrue(worthAnEcho(mem("Flight to Goa", CaptureSource.EMAIL, "Travel"), emptyList()))
        assertTrue(worthAnEcho(mem("Concert tickets", CaptureSource.EMAIL, "Events"), emptyList()))
    }

    @Test
    fun aBigTransferIsNotASpend() =
        assertFalse(worthAnEcho(mem("To savings — INR 50000.0", CaptureSource.UPI_MESSAGE, "Receipts"), listOf(spend(50000.0, TxnType.TRANSFER))))
}
