package com.keepsakeai.app

import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.data.preferences.ReminderTwins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderTwinsTest {
    private val day = 24L * 60 * 60 * 1000
    private val tue = 1_765_180_800_000L // 8 Dec 2025 08:00 UTC; same local day for +/- a few hours

    private fun rem(id: Long, title: String, at: Long = tue, status: String = "suggested") =
        KeepReminder(id, title, at, "due", 0L, status = status, hasTime = false)

    @Test fun sameBillOnSameDayAreTwins() {
        assertTrue(ReminderTwins.twins(rem(1, "Pay credit card"), rem(2, "Pay credit card bill")))
        assertTrue(ReminderTwins.twins(rem(1, "Pay: credit card"), rem(2, "Pay credit card")))
    }

    @Test fun differentDayOrSubjectAreNot() {
        assertFalse(ReminderTwins.twins(rem(1, "Pay credit card"), rem(2, "Pay credit card", tue + 30 * day)))
        assertFalse(ReminderTwins.twins(rem(1, "Pay credit card"), rem(2, "Renew car insurance")))
        assertFalse(ReminderTwins.twins(rem(1, "Pay credit card", status = "dismissed"), rem(2, "Pay credit card")))
    }

    @Test fun collapseKeepsTheOneWithAReminderSet() {
        val list = listOf(rem(1, "Pay credit card bill"), rem(2, "Pay: credit card", status = "scheduled"), rem(3, "Pay: credit card", status = "scheduled"))
        assertEquals(listOf(2L), ReminderTwins.collapse(list).map { it.id })
    }

    @Test fun collapseLeavesDifferentThingsAlone() {
        val list = listOf(rem(1, "Pay credit card"), rem(2, "Pay electricity bill"))
        assertEquals(2, ReminderTwins.collapse(list).size)
    }
}
