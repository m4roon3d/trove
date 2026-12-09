package com.keepsakeai.app.capture

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Parcels on their way, from shop and courier SMS: "Out for delivery", "Arriving today", "Delivered".
 * Pure, unit-tested.
 */
object Deliveries {
    enum class Stage { SHIPPED, ARRIVING, OUT_FOR_DELIVERY, DELIVERED }

    data class Update(val shop: String, val item: String?, val stage: Stage, val at: Long, val key: String, val eta: LocalDate?)

    private val shops = listOf(
        "amazon" to "Amazon", "flipkart" to "Flipkart", "myntra" to "Myntra", "meesho" to "Meesho", "ajio" to "AJIO", "nykaa" to "Nykaa",
        "bigbasket" to "BigBasket", "tatacliq" to "Tata CLiQ", "croma" to "Croma", "jiomart" to "JioMart", "firstcry" to "FirstCry",
        "ekart" to "Ekart", "delhivery" to "Delhivery", "bluedart" to "Blue Dart", "blue dart" to "Blue Dart", "xpressbees" to "XpressBees",
        "shadowfax" to "Shadowfax", "dtdc" to "DTDC", "ecom express" to "Ecom Express", "india post" to "India Post", "indiapost" to "India Post",
        "dunzo" to "Dunzo", "porter" to "Porter", "shiprocket" to "Shiprocket",
    )

    fun parse(sender: String, body: String, at: Long, zone: ZoneId = ZoneId.systemDefault()): Update? {
        val lower = body.lowercase(Locale.ROOT)
        val from = (sender + " " + lower).lowercase(Locale.ROOT)
        val shop = shops.firstOrNull { (k, _) -> k in from || k.replace(" ", "") in sender.lowercase(Locale.ROOT) }?.second ?: return null
        if (listOf("otp for", "refund", "return pickup", "pickup", "cancelled", "canceled", "offer", "sale", "% off", "coupon").any { it in lower } &&
            "out for delivery" !in lower) return null
        val today = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val stage = when {
            Regex("""\bdelivered\b""").containsMatchIn(lower) && !Regex("""will be delivered|to be delivered|be delivered""").containsMatchIn(lower) -> Stage.DELIVERED
            "out for delivery" in lower -> Stage.OUT_FOR_DELIVERY
            Regex("""arriving today|delivered today|deliver(?:ed)? it today|will be delivered today|arrive today""").containsMatchIn(lower) -> Stage.ARRIVING
            Regex("""arriving|will be delivered|expected delivery|delivery by|arrive by""").containsMatchIn(lower) -> Stage.ARRIVING
            Regex("""shipped|dispatched|in transit""").containsMatchIn(lower) -> Stage.SHIPPED
            else -> return null
        }
        val eta = when {
            stage == Stage.OUT_FOR_DELIVERY || Regex("""today""").containsMatchIn(lower) -> today
            "tomorrow" in lower -> today.plusDays(1)
            else -> Regex("""(?:by|on|arriving)\s+(?:[a-z]+,\s*)?(\d{1,2})(?:st|nd|rd|th)?\s+([a-z]{3,9})""").find(lower)?.let { m ->
                val mo = java.time.Month.entries.firstOrNull { it.name.lowercase(Locale.ROOT).startsWith(m.groupValues[2].take(3)) }
                mo?.let { runCatching { LocalDate.of(today.year, it, m.groupValues[1].toInt()).let { d -> if (d.isBefore(today.minusDays(30))) d.plusYears(1) else d } }.getOrNull() }
            }
        }
        // The item: quoted, or after "your" up to "is/has/will/was".
        val item = Regex("""["“']([^"”']{3,50})["”']""").find(body)?.groupValues?.get(1)
            ?: Regex("""your\s+(?:order\s+(?:for|of)\s+)?(.{3,40}?)\s+(?:is|has|will|was|with)\b""", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)
                ?.takeIf { it.lowercase(Locale.ROOT) !in setOf("order", "package", "parcel", "shipment", "item", "amazon order", "flipkart order") }
        val order = Regex("""(?:order|awb|tracking|shipment)\s*(?:id|no\.?|number|#)?\s*[:#]?\s*([A-Z0-9-]{6,})""", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)
        val key = shop + ":" + (order ?: item?.lowercase(Locale.ROOT) ?: today.toString())
        return Update(shop, item?.trim(), stage, at, key, eta)
    }

    /** Latest word on each parcel; what to show: on its way today or tomorrow, or delivered today. */
    fun current(updates: List<Update>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Update> =
        updates.groupBy { it.key }.values.map { it.maxBy { u -> u.at } }.filter { u ->
            val day = Instant.ofEpochMilli(u.at).atZone(zone).toLocalDate()
            when (u.stage) {
                Stage.DELIVERED -> day == today
                Stage.OUT_FOR_DELIVERY -> day == today
                else -> u.eta != null && !u.eta.isBefore(today) && !u.eta.isAfter(today.plusDays(1))
            }
        }.sortedWith(compareBy<Update> { it.stage == Stage.DELIVERED }.thenByDescending { it.at })
}
