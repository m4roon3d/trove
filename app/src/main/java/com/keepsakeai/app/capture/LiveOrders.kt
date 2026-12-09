package com.keepsakeai.app.capture

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * Food orders, groceries and rides in progress, read from the apps' own notifications ("arriving in 12 mins",
 * "Your captain is 3 min away"). Only the latest word per app is kept, for the widget. Parsing is pure, unit-tested.
 */
object LiveOrders {
    enum class Stage { PLACED, PREPARING, ON_THE_WAY, ARRIVING, ARRIVED, DONE }

    data class App(val pkg: String, val name: String, val ride: Boolean)

    data class Update(
        val pkg: String, val app: String, val ride: Boolean, val stage: Stage,
        /** Minutes away when the notification was posted, if it said. */
        val minutes: Int?,
        /** The notification's own short line, tidied, for the second line on the widget. */
        val line: String,
        val at: Long,
    )

    val apps = listOf(
        App("in.swiggy.android", "Swiggy", false), App("com.application.zomato", "Zomato", false),
        App("com.zeptoconsumerapp", "Zepto", false), App("com.grofers.customerapp", "Blinkit", false),
        App("com.bigbasket.mobileapp", "BigBasket", false), App("com.dunzo.user", "Dunzo", false),
        App("com.done.faasos", "EatSure", false), App("com.dominos", "Domino's", false), App("com.mcdonalds.app", "McDonald's", false),
        App("com.ubercab", "Uber", true), App("com.olacabs.customer", "Ola", true), App("com.rapido.passenger", "Rapido", true),
        App("com.nammayatri", "Namma Yatri", true), App("in.juspay.nammayatri", "Namma Yatri", true), App("com.blablacar", "BlaBlaCar", true),
    )

    fun appFor(pkg: String): App? = apps.firstOrNull { it.pkg == pkg }

    private val minutes = Regex("""(\d{1,3})\s*(?:-\s*\d{1,3}\s*)?(?:mins?|minutes?)\b""")
    private val promo = Regex("""% off|offer|cashback|coupon|free delivery|deal|flat ₹|use code|hungry\?|craving|order now|try |rate your|how was|feedback""")

    /**
     * What an app's notification says about an order or ride in progress, or null for anything else (offers, ratings).
     * [ongoing] is true for the sticky "live tracking" notifications, which are trusted more.
     */
    fun parse(pkg: String, title: String, text: String, at: Long, ongoing: Boolean): Update? {
        val app = appFor(pkg) ?: return null
        val both = "$title $text".trim()
        val lower = both.lowercase(Locale.ROOT).replace(Regex("""(will|to|should) be delivered"""), "arriving")
        if (lower.isBlank()) return null
        if (promo.containsMatchIn(lower) && !ongoing) return null
        val stage = when {
            Regex("""\b(delivered|enjoy your (meal|order)|order complete|trip (ended|complete)|ride (ended|complete)|reached your destination|you've arrived)\b""").containsMatchIn(lower) -> Stage.DONE
            Regex("""\b(has arrived|is here|reached your location|at your (door|location|pickup)|arrived at|waiting for you|is outside)\b""").containsMatchIn(lower) -> Stage.ARRIVED
            Regex("""\b(arriving|almost there|nearby|away\b|about to reach|reaching)\b""").containsMatchIn(lower) -> Stage.ARRIVING
            Regex("""\b(on the way|on its way|picked up|out for delivery|heading to you|en route|on trip|ride started|trip started)\b""").containsMatchIn(lower) -> Stage.ON_THE_WAY
            Regex("""\b(preparing|being prepared|packing|packed|accepted|confirmed|assigned|driver is coming|captain is coming|is coming to pick)\b""").containsMatchIn(lower) -> Stage.PREPARING
            Regex("""\b(order placed|order received|looking for|finding (a )?(driver|captain|ride))\b""").containsMatchIn(lower) -> Stage.PLACED
            ongoing && minutes.containsMatchIn(lower) -> Stage.ARRIVING
            else -> return null
        }
        val mins = minutes.find(lower)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..180 }
        // OTPs are for the rider to read out, not for a home screen.
        val line = (text.ifBlank { title }).replace(Regex("""\b(otp|pin)\b[^\d]{0,12}\d{3,6}""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ").trim().take(90)
        return Update(app.pkg, app.name, app.ride, stage, mins, line, at)
    }

    /** Still worth showing at [now]: in progress for up to 90 minutes since the last word, finished ones for 15. */
    fun live(u: Update, now: Long): Boolean {
        val age = now - u.at
        return age >= 0 && age < if (u.stage == Stage.DONE) 15 * 60_000L else 90 * 60_000L
    }

    /** Minutes still to go at [now], counting down from what the notification said. */
    fun minutesLeft(u: Update, now: Long): Int? = u.minutes?.let { (it - ((now - u.at) / 60_000L).toInt()).coerceAtLeast(0) }

    fun headline(u: Update, now: Long): String {
        val left = minutesLeft(u, now)
        val what = if (u.ride) "${u.app} ride" else "${u.app} order"
        return when (u.stage) {
            Stage.DONE -> if (u.ride) "${u.app} trip ended" else "${u.app} order delivered"
            Stage.ARRIVED -> if (u.ride) "${u.app} driver is here" else "${u.app} order is at your door"
            Stage.ARRIVING, Stage.ON_THE_WAY -> when {
                left == null -> "$what on the way"
                left <= 1 -> "$what arriving now"
                else -> "$what · $left min away"
            }
            Stage.PREPARING -> if (u.ride) "${u.app} driver on the way to you" + (left?.let { " · $it min" } ?: "") else "${u.app} order being prepared"
            Stage.PLACED -> if (u.ride) "Finding your ${u.app} ride" else "${u.app} order placed"
        }
    }

    // ── Kept on the phone ─────────────────────────────

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("live_orders", Context.MODE_PRIVATE)

    fun save(c: Context, u: Update) {
        val o = JSONObject().put("pkg", u.pkg).put("app", u.app).put("ride", u.ride).put("stage", u.stage.name)
            .put("min", u.minutes ?: -1).put("line", u.line).put("at", u.at)
        prefs(c).edit().putString(u.pkg, o.toString()).apply()
    }

    /** The app's live notification went away: if it was mid-way, treat the order or ride as finished. */
    fun ended(c: Context, pkg: String, now: Long = System.currentTimeMillis()) {
        val u = get(c, pkg) ?: return
        if (u.stage != Stage.DONE && now - u.at < 3 * 60 * 60_000L) prefs(c).edit().remove(pkg).apply()
    }

    fun get(c: Context, pkg: String): Update? = prefs(c).getString(pkg, null)?.let { s ->
        runCatching {
            val o = JSONObject(s)
            Update(o.getString("pkg"), o.getString("app"), o.optBoolean("ride"), Stage.valueOf(o.getString("stage")),
                o.optInt("min", -1).takeIf { it >= 0 }, o.optString("line"), o.getLong("at"))
        }.getOrNull()
    }

    fun current(c: Context, now: Long = System.currentTimeMillis()): List<Update> =
        apps.map { it.pkg }.distinct().mapNotNull { get(c, it) }.filter { live(it, now) }.sortedByDescending { it.at }
}
