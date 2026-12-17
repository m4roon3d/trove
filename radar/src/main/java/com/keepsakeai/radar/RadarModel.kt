package com.keepsakeai.radar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

const val DAY_MS = 24L * 60 * 60 * 1000

enum class Group(val label: String) {
    HOME("Home & gadgets"), VEHICLE("Vehicle"), INSURANCE("Insurance"), IDS("IDs & licences"),
    PLANS("Memberships & plans"), OTHER("Other");

    companion object { fun of(s: String?) = entries.firstOrNull { it.name.equals(s, true) } ?: OTHER }
}

/** "warranty": a product's cover ends. "renewal": something you renew (insurance, passport, PUC, a plan). */
data class Item(
    val id: Long,
    val name: String,
    val group: Group,
    val kind: String = "warranty",
    val brand: String = "",
    val model: String = "",
    val serial: String = "",
    val seller: String = "",
    val price: String = "",
    val purchaseMillis: Long = 0L,
    val endsMillis: Long = 0L,
    val serviceContact: String = "",
    val notes: String = "",
    val photo: String? = null,
    /** The matching card in trove, once posted (or the trove expiry this came from). */
    val troveId: Long? = null,
)

/** A repair, service visit, complaint or AMC against an item. */
data class Claim(val id: Long, val itemId: Long, val atMillis: Long, val type: String, val ref: String = "", val notes: String = "", val cost: String = "")

enum class Status { ENDED, SOON, LATER, NO_DATE }

/** Pure rules for Radar. Unit-tested. */
object Radar {
    val claimTypes = listOf("Repair", "Service visit", "Complaint", "AMC", "Renewed", "Other")

    fun startOfDay(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun daysLeft(i: Item, now: Long): Int? =
        if (i.endsMillis <= 0) null else Math.floorDiv(startOfDay(i.endsMillis) - startOfDay(now), DAY_MS).toInt()

    fun status(i: Item, now: Long): Status {
        val d = daysLeft(i, now) ?: return Status.NO_DATE
        return when { d < 0 -> Status.ENDED; d <= 30 -> Status.SOON; else -> Status.LATER }
    }

    /** The end date from a purchase date and a cover period in months, at 9 am. */
    fun endFrom(purchaseMillis: Long, months: Int): Long {
        val d = Instant.ofEpochMilli(purchaseMillis).atZone(ZoneId.systemDefault()).toLocalDate().plusMonths(months.toLong()).minusDays(1)
        return at9(d)
    }

    fun at9(d: LocalDate): Long = d.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * The title trove shows. Its words matter: trove's renewal agent spots "warranty", "insurance", "passport",
     * "PUC", "licence"… and writes a how-to-renew guide before the date.
     */
    fun troveTitle(i: Item): String = when {
        i.kind == "warranty" && !i.name.contains("warranty", true) -> "${i.name} warranty ends"
        i.kind == "warranty" -> "${i.name} ends"
        else -> "${i.name} expires"
    }

    private val groupWords = listOf(
        Group.VEHICLE to Regex("(?i)\\b(car|bike|scooter|two.?wheeler|vehicle|puc|pollution|fastag|rc\\b|registration certificate|tyre)"),
        Group.INSURANCE to Regex("(?i)insurance|policy|mediclaim|cover\\b"),
        Group.IDS to Regex("(?i)passport|visa|licen[cs]e|aadhaar|\\bpan\\b|voter"),
        Group.PLANS to Regex("(?i)membership|subscription|gym|plan\\b|amc|broadband|domain"),
        Group.HOME to Regex("(?i)warranty|guarantee|tv|fridge|refrigerator|washing|ac\\b|air.?con|laptop|phone|mixer|purifier|geyser|microwave|inverter|chimney|oven|camera|watch"),
    )

    /** A first guess at the group from a name or trove title. */
    fun guessGroup(text: String): Group {
        // Vehicle insurance is insurance; the car itself is a vehicle.
        if (Regex("(?i)insurance|policy|mediclaim").containsMatchIn(text)) return Group.INSURANCE
        return groupWords.firstOrNull { it.second.containsMatchIn(text) }?.first ?: Group.OTHER
    }

    /** A Radar name from a trove title like "Samsung TV warranty ends". */
    fun nameFromTroveTitle(title: String): String =
        title.replace(Regex("(?i)\\s+(warranty\\s+)?(ends|ending|expires|expiring|renews|due|matures)\\b.*$"), "").trim()
            .ifBlank { title }

    /** trove expiries not yet in Radar. */
    fun <T> notYetIn(items: List<Item>, troveIds: List<Pair<Long, T>>): List<T> {
        val have = items.mapNotNull { it.troveId }.toSet()
        return troveIds.filter { it.first !in have }.map { it.second }
    }
}
