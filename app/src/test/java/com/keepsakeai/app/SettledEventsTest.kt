package com.keepsakeai.app

import com.keepsakeai.app.calendar.CalEvent
import com.keepsakeai.app.calendar.SettledEvents
import com.keepsakeai.app.calendar.SettledEvents.Done
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettledEventsTest {
    private val day = 24L * 60 * 60 * 1000
    private val tomorrow = 1_765_200_000_000L
    private val bill = CalEvent(1, "Pay credit card bill", tomorrow, tomorrow + day, allDay = true)

    @Test fun tickedTodoWithSameSubjectSettlesTheEvent() {
        assertTrue(SettledEvents.isSettled(bill, listOf(Done("pay credit card bill", tomorrow - day)), emptyList()))
    }

    @Test fun lastMonthsTodoDoesNotHideThisMonthsBill() {
        assertFalse(SettledEvents.isSettled(bill, listOf(Done("Pay credit card bill", tomorrow - 30 * day)), emptyList()))
    }

    @Test fun unrelatedTodoDoesNotHideIt() {
        assertFalse(SettledEvents.isSettled(bill, listOf(Done("Buy kasa sudhakalpa", tomorrow - day)), emptyList()))
    }

    @Test fun matchingPaymentSettlesIt() {
        assertTrue(SettledEvents.isSettled(bill, emptyList(), listOf("HDFC Credit Card" to tomorrow - day)))
    }

    @Test fun unrelatedPaymentDoesNotSettleIt() {
        assertFalse(SettledEvents.isSettled(bill, emptyList(), listOf("Zomato" to tomorrow - day)))
    }

    @Test fun sameSubjectNeedsRealOverlap() {
        assertTrue(SettledEvents.sameSubject("Dentist appointment", "dentist appointment at 5"))
        assertFalse(SettledEvents.sameSubject("Team lunch", "Dentist appointment"))
    }
}
