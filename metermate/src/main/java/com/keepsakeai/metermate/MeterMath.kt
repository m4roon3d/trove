package com.keepsakeai.metermate

import kotlin.math.max
import kotlin.math.roundToInt

const val DAY_MS = 24L * 60 * 60 * 1000

/** One meter photo or typed reading: the cumulative kWh on the meter at that moment. */
data class Reading(val id: Long, val atMillis: Long, val kwh: Double, val photo: String? = null)

/**
 * The bill cycle and tariff, mostly read off your last BESCOM bill.
 * [freeUnits] is your Gruha Jyothi entitlement (0 if you're not in the scheme).
 */
data class Plan(
    val startReading: Double = 0.0,
    val startMillis: Long = 0L,
    val cycleDays: Int = 30,
    /** Energy charge per unit, worked out from the bill (energy charges ÷ units). */
    val ratePerUnit: Double = 0.0,
    val fixedPerMonth: Double = 0.0,
    /** Tax, FAC, true-up instalments and the rest, per month. */
    val otherPerMonth: Double = 0.0,
    val freeUnits: Int = 0,
) {
    val ready get() = startMillis > 0 && ratePerUnit > 0
    val inScheme get() = freeUnits > 0
}

enum class Outlook { NO_DATA, FREE, CLOSE, OVER_FREE, LOSES_SCHEME, NORMAL }

data class Cycle(
    val unitsSoFar: Double,
    val daysGone: Double,
    val daysLeft: Double,
    val perDay: Double,
    val projected: Double,
    val estimate: Double,
    val outlook: Outlook,
    /** Units a day you can still use and stay inside the free limit; null outside the scheme or once past it. */
    val budgetPerDay: Double?,
    val endMillis: Long,
)

/** Pure sums for Meter Mate. Unit-tested. */
object MeterMath {
    /** The Gruha Jyothi ceiling: above this in a month, the whole bill is payable. */
    const val SCHEME_CAP = 200

    /** What a month of [units] would cost on [plan]. An estimate: the real bill adds rounding and adjustments. */
    fun bill(units: Double, plan: Plan): Double {
        val u = max(0.0, units)
        return when {
            plan.inScheme && u <= plan.freeUnits -> 0.0
            plan.inScheme && u <= SCHEME_CAP -> (u - plan.freeUnits) * plan.ratePerUnit + plan.otherPerMonth
            else -> u * plan.ratePerUnit + plan.fixedPerMonth + plan.otherPerMonth
        }
    }

    /**
     * Usage per day: the slope of the last two weeks of readings when there are enough, else the cycle average.
     * Recent days count more, since the geyser in December isn't the fan in May.
     */
    fun perDay(readings: List<Reading>, plan: Plan, now: Long): Double {
        val inCycle = readings.filter { it.atMillis >= plan.startMillis }.sortedBy { it.atMillis }
        val recent = inCycle.filter { it.atMillis >= now - 14 * DAY_MS }
        if (recent.size >= 2) {
            val a = recent.first(); val b = recent.last()
            val days = (b.atMillis - a.atMillis).toDouble() / DAY_MS
            if (days >= 2) return max(0.0, (b.kwh - a.kwh) / days)
        }
        val last = inCycle.lastOrNull() ?: return 0.0
        val days = (last.atMillis - plan.startMillis).toDouble() / DAY_MS
        return if (days >= 0.5) max(0.0, (last.kwh - plan.startReading) / days) else 0.0
    }

    fun cycle(readings: List<Reading>, plan: Plan, now: Long): Cycle {
        val end = plan.startMillis + plan.cycleDays * DAY_MS
        val last = readings.filter { it.atMillis >= plan.startMillis }.maxByOrNull { it.atMillis }
        if (!plan.ready || last == null) {
            return Cycle(0.0, 0.0, plan.cycleDays.toDouble(), 0.0, 0.0, 0.0, Outlook.NO_DATA, null, end)
        }
        val soFar = max(0.0, last.kwh - plan.startReading)
        val gone = ((last.atMillis - plan.startMillis).toDouble() / DAY_MS).coerceIn(0.0, plan.cycleDays.toDouble())
        val left = max(0.0, plan.cycleDays - gone)
        val rate = perDay(readings, plan, now)
        val projected = soFar + rate * left
        val outlook = when {
            !plan.inScheme -> Outlook.NORMAL
            projected > SCHEME_CAP -> Outlook.LOSES_SCHEME
            projected > plan.freeUnits -> Outlook.OVER_FREE
            projected >= plan.freeUnits * 0.9 -> Outlook.CLOSE
            else -> Outlook.FREE
        }
        val budget = if (plan.inScheme && soFar < plan.freeUnits && left >= 0.5) (plan.freeUnits - soFar) / left else null
        return Cycle(soFar, gone, left, rate, projected, bill(projected, plan), outlook, budget, end)
    }

    /** Usage per day between each pair of readings, for the chart: (end of span, units a day). */
    fun daily(readings: List<Reading>): List<Pair<Long, Double>> =
        readings.sortedBy { it.atMillis }.zipWithNext().mapNotNull { (a, b) ->
            val days = (b.atMillis - a.atMillis).toDouble() / DAY_MS
            if (days < 0.25) null else b.atMillis to max(0.0, (b.kwh - a.kwh) / days)
        }

    /** A typed or read value that goes backwards, or jumps implausibly, is probably a misread. */
    fun looksWrong(kwh: Double, readings: List<Reading>, at: Long): String? {
        val prev = readings.filter { it.atMillis <= at }.maxByOrNull { it.atMillis } ?: return null
        if (kwh < prev.kwh) return "That's lower than your last reading (${fmt(prev.kwh)})."
        val days = max(1.0, (at - prev.atMillis).toDouble() / DAY_MS)
        if ((kwh - prev.kwh) / days > 80) return "That's over 80 units a day since your last reading. Check the digits."
        return null
    }

    fun fmt(x: Double): String = if (x == x.roundToInt().toDouble()) x.roundToInt().toString() else "%.1f".format(x)
}
