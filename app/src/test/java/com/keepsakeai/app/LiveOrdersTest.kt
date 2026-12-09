package com.keepsakeai.app

import com.keepsakeai.app.capture.LiveOrders
import com.keepsakeai.app.capture.LiveOrders.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveOrdersTest {
    private val t = 1_765_000_000_000L

    @Test fun foodOrderOnTheWay() {
        val u = LiveOrders.parse("in.swiggy.android", "Your order is on the way", "Ramesh is arriving in 14 mins with your order", t, ongoing = true)!!
        assertEquals(Stage.ARRIVING, u.stage)
        assertEquals(14, u.minutes)
        assertEquals("Swiggy order · 9 min away", LiveOrders.headline(u, t + 5 * 60_000L))
    }

    @Test fun rideArrivedHidesOtp() {
        val u = LiveOrders.parse("com.ubercab", "Your driver has arrived", "Share OTP 4821 with Suresh. White Swift KA01AB1234", t, ongoing = true)!!
        assertEquals(Stage.ARRIVED, u.stage)
        assertFalse(u.line.contains("4821"))
        assertEquals("Uber driver is here", LiveOrders.headline(u, t))
    }

    @Test fun deliveredAndFutureTense() {
        assertEquals(Stage.DONE, LiveOrders.parse("com.application.zomato", "Order delivered", "Enjoy your meal!", t, false)!!.stage)
        assertEquals(Stage.ARRIVING, LiveOrders.parse("com.zeptoconsumerapp", "Zepto", "Your order will be delivered in 8 minutes", t, false)!!.stage)
    }

    @Test fun offersAndOtherAppsIgnored() {
        assertNull(LiveOrders.parse("in.swiggy.android", "Hungry?", "Flat 50% off on your next order. Use code YUM", t, false))
        assertNull(LiveOrders.parse("com.whatsapp", "Ravi", "on the way", t, true))
    }

    @Test fun staysOnlyWhileFresh() {
        val u = LiveOrders.parse("com.olacabs.customer", "Driver on the way", "Arriving in 4 min", t, true)!!
        assertTrue(LiveOrders.live(u, t + 30 * 60_000L))
        assertFalse(LiveOrders.live(u, t + 2 * 60 * 60_000L))
        val done = u.copy(stage = Stage.DONE)
        assertFalse(LiveOrders.live(done, t + 20 * 60_000L))
    }
}
