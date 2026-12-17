package com.keepsakeai.metermate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MeterMathTest {
    private val start = 1_700_000_000_000L
    private val plan = Plan(startReading = 1000.0, startMillis = start, cycleDays = 30, ratePerUnit = 7.0, fixedPerMonth = 220.0, otherPerMonth = 30.0, freeUnits = 150)

    private fun r(day: Double, kwh: Double) = Reading((day * 10).toLong(), start + (day * DAY_MS).toLong(), kwh)

    @Test fun billInsideFreeLimitIsZero() = assertEquals(0.0, MeterMath.bill(140.0, plan), 0.001)

    @Test fun billBetweenFreeAndCapPaysTheExcess() = assertEquals(20 * 7.0 + 30.0, MeterMath.bill(170.0, plan), 0.001)

    @Test fun billAboveCapPaysEverything() = assertEquals(210 * 7.0 + 220 + 30, MeterMath.bill(210.0, plan), 0.001)

    @Test fun billWithoutSchemePaysEverything() =
        assertEquals(100 * 7.0 + 220 + 30, MeterMath.bill(100.0, plan.copy(freeUnits = 0)), 0.001)

    @Test fun projectsFromRecentSlope() {
        val readings = listOf(r(0.0, 1000.0), r(5.0, 1020.0), r(10.0, 1050.0))
        val c = MeterMath.cycle(readings, plan, start + 10 * DAY_MS)
        assertEquals(50.0, c.unitsSoFar, 0.001)
        assertEquals(5.0, c.perDay, 0.001)   // 50 units over the 10 days in the last fortnight
        assertEquals(150.0, c.projected, 0.001)
        assertEquals(Outlook.CLOSE, c.outlook)
        assertNotNull(c.budgetPerDay)
        assertEquals(5.0, c.budgetPerDay!!, 0.001)
    }

    @Test fun warnsWhenItWillLoseTheScheme() {
        val readings = listOf(r(0.0, 1000.0), r(10.0, 1090.0))
        assertEquals(Outlook.LOSES_SCHEME, MeterMath.cycle(readings, plan, start + 10 * DAY_MS).outlook)
    }

    @Test fun noDataBeforeFirstReading() =
        assertEquals(Outlook.NO_DATA, MeterMath.cycle(emptyList(), plan, start).outlook)

    @Test fun flagsBackwardsReading() {
        assertNotNull(MeterMath.looksWrong(990.0, listOf(r(0.0, 1000.0)), start + DAY_MS))
        assertNull(MeterMath.looksWrong(1006.0, listOf(r(0.0, 1000.0)), start + DAY_MS))
    }
}
