package com.keepsakeai.app

import com.keepsakeai.app.capture.UpiMessageParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardPaymentTest {
    private fun paid(body: String) = UpiMessageParser.cardPaymentReceived("VM-HDFCBK", body)

    @Test fun issuerConfirmationsAreCardBillPayments() {
        paid("Payment of Rs 25,000.00 has been received towards your HDFC Bank Credit Card XX1234 on 08-12-2026. Thank you.")!!.let {
            assertEquals(25000.0, it.amount, 0.01); assertEquals("1234", it.card)
        }
        paid("We have received payment of Rs.5,000.00 on 08/12/26 for your SBI Credit Card ending 4321. Thank you.")!!.let {
            assertEquals(5000.0, it.amount, 0.01); assertEquals("4321", it.card)
        }
        paid("Dear Customer, Payment of INR 12,345.00 has been credited to your ICICI Bank Credit Card XX5678 on 08-Dec-26.")!!.let {
            assertEquals(12345.0, it.amount, 0.01); assertEquals("5678", it.card)
        }
        paid("Payment of INR 3000 received on your Axis Bank Credit Card no. XX9012 on 08-12-26")!!.let {
            assertEquals(3000.0, it.amount, 0.01); assertEquals("9012", it.card)
        }
    }

    @Test fun billsDueSpendsAndBankDebitsAreNot() {
        assertNull(paid("Total amount due Rs 25,000 for your HDFC Bank Credit Card XX1234 is due on 15-12-26."))
        assertNull(paid("Rs 500 spent on your HDFC Bank Credit Card XX1234 at AMAZON on 08-12-26."))
        assertNull(paid("Rs 25000 debited from A/c XX12 for HDFC Credit Card payment. Ref 123456789012"))
        assertNull(paid("Rs 1,000 credited to your A/c XX12 from RAVI. UPI Ref 123456789012"))
    }

    @Test fun bankDebitForACardBillStillParsesAsACardBill() {
        val p = UpiMessageParser.parse("AX-HDFCBK", "Rs 25000.00 debited from A/c XX1111 on 08-12-26 for Credit Card payment to card XX1234. Ref 123456789012")
        assertEquals("Card bill", p?.category)
    }
}
