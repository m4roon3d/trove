package com.keepsakeai.app

import com.keepsakeai.app.capture.Deliveries
import com.keepsakeai.app.finance.CardStatement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StatementsDeliveriesTest {
    private val today = LocalDate.of(2026, 12, 9)
    private val zone = ZoneId.of("Asia/Kolkata")
    private val nineAm = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun cardStatements() {
        CardStatement.parse("Axis Bank Credit Card XX3092 statement: Total Amount Due INR 45,701.06, Minimum Amount Due INR 2,290.00, Due Date 15-12-26.", today)!!.let {
            assertEquals("3092", it.card); assertEquals(45701.06, it.totalDue, 0.01); assertEquals(2290.0, it.minDue!!, 0.01)
            assertEquals(LocalDate.of(2026, 12, 15), it.dueDate)
        }
        CardStatement.parse("Your SBI Card ending 4321 statement is generated. Minimum Amt Due Rs.400; Total Amt Due Rs.8,000. Pay by 15 Dec 2026", today)!!.let {
            assertEquals(8000.0, it.totalDue, 0.01); assertEquals(400.0, it.minDue!!, 0.01); assertEquals(LocalDate.of(2026, 12, 15), it.dueDate)
        }
        CardStatement.parse("ICICI Bank Credit Card XX1234: Total Amount Due INR 5,000.00; Minimum Amount Due INR 250.00; Due Date 15/12/2026", today)!!.let {
            assertEquals("1234", it.card); assertEquals(LocalDate.of(2026, 12, 15), it.dueDate)
        }
        assertNull(CardStatement.parse("Payment of Rs 25,000 received towards your Credit Card XX1234. Thank you", today))
        assertNull(CardStatement.parse("Rs 500 spent on your Credit Card XX1234 at AMAZON on 08-12-26", today))
    }

    @Test fun deliveries() {
        val ofd = Deliveries.parse("AX-AMAZON", "Out for delivery: Your package with \"boAt Airdopes 141\" will be delivered today by 8 PM. Track at amzn.in/xyz", nineAm, zone)!!
        assertEquals("Amazon", ofd.shop); assertEquals(Deliveries.Stage.OUT_FOR_DELIVERY, ofd.stage); assertEquals("boAt Airdopes 141", ofd.item)
        val done = Deliveries.parse("JD-FLPKRT", "Delivered: Your Flipkart order OD1234567890 has been delivered. Rate your experience.", nineAm, zone)!!
        assertEquals(Deliveries.Stage.DELIVERED, done.stage)
        val tomorrow = Deliveries.parse("VM-DELHVY", "Your Myntra shipment AWB 99887766 is arriving tomorrow.", nineAm, zone)!!
        assertEquals(today.plusDays(1), tomorrow.eta)
        assertNull(Deliveries.parse("AX-AMAZON", "Great Indian Sale! 60% off on headphones.", nineAm, zone))
        assertEquals(3, Deliveries.current(listOf(ofd, done, tomorrow), today, zone).size)
        // Latest word wins: the same parcel delivered later today shows as delivered.
        val later = ofd.copy(stage = Deliveries.Stage.DELIVERED, at = nineAm + 3_600_000)
        assertEquals(Deliveries.Stage.DELIVERED, Deliveries.current(listOf(ofd, later), today, zone).single().stage)
    }
}
