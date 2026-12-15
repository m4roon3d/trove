package com.keepsakeai.app

import com.keepsakeai.app.agent.Renewals
import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.expiry.Expiries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenewalsTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private fun exp(id: Long, title: String, inDays: Int) = KeepReminder(id, title, now + inDays * day, Expiries.KIND, 0L, "suggested")

    @Test fun kinds() {
        assertEquals("passport", Renewals.kindOf("Passport (Ramanaa)")!!.name)
        assertEquals("vehicle insurance", Renewals.kindOf("Car insurance – ICICI Lombard")!!.name)
        assertEquals("insurance policy", Renewals.kindOf("Star Health policy")!!.name)
        assertEquals("PUC certificate", Renewals.kindOf("PUC for KA05")!!.name)
        assertNull(Renewals.kindOf("Domino's coupon"))
    }

    @Test fun dueWithinLeadTime() {
        val due = Renewals.due(listOf(
            exp(1, "Passport", 150),            // inside 180
            exp(2, "Driving licence", 90),      // outside 60
            exp(3, "PUC certificate", 5),
            exp(4, "Bike insurance", -3),       // just ended: still help
            exp(5, "Gift coupon", 3),
        ), now).map { it.first.id }
        assertEquals(listOf(4L, 3L, 1L), due)
        assertTrue(Renewals.prompt(exp(1, "Passport", 150), Renewals.kindOf("Passport")!!, 150).contains("in 150 days"))
    }
}
