package com.keepsakeai.app

import com.keepsakeai.app.capture.UpiMessageParser
import com.keepsakeai.app.intents.engine.IntentMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exact Axis Bank message for a credit card bill paid from a savings account (8 Dec 2026). */
class AxisCardBillTest {
    private val sms = "Debit INR 40080.00\nAxis Bank A/c XX0284\n08-12-26 05:52:21\nCreditCard Payment XX 3092\nWhatsApp BAL to 917036165000\nNot You? SMS BLOCKALL CustID to 919951860002"

    @Test fun readsAsACardBill() {
        assertNull(UpiMessageParser.cardPaymentReceived("JK-AXISBK-S", sms))
        val p = UpiMessageParser.parse("JK-AXISBK-S", sms)!!
        assertEquals(40080.0, p.amount, 0.01)
        assertEquals("Card bill", p.category)
        assertEquals("Credit card bill XX3092", p.merchant)
        assertEquals("0284", p.account)
        assertEquals("3092", p.toAccount)
    }

    @Test fun settlesTheBillToDoAndReminders() {
        val due = java.time.LocalDate.of(2026, 12, 8).atTime(9, 0).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        val paid = java.time.LocalDate.of(2026, 12, 8).atTime(5, 52).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        listOf("Pay credit card bill", "Pay: credit card", "Pay credit card", "Credit card bill due").forEach { t ->
            assertTrue(t, IntentMatch.settlesByPayment(t, due, "Credit card bill XX3092", paid))
        }
    }
}
