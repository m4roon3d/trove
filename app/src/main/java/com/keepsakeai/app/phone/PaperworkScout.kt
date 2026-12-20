package com.keepsakeai.app.phone

import com.keepsakeai.app.data.preferences.KeepReminder
import java.util.Locale

/**
 * Finds policies, IDs, warranties and certificates on the phone whose text carries an end date, and names them
 * well enough to keep as expiries ("Car insurance · KA03MX1234"). Reads the phone index's on-device text only:
 * nothing goes to Gemini. Pure and unit-tested.
 */
object PaperworkScout {
    data class Find(val uri: String, val title: String, val endsAt: Long, val what: String)

    private const val DAY = 24 * 60 * 60 * 1000L
    private val plate = Regex("""\b([A-Z]{2})\s?-?(\d{1,2})\s?-?([A-Z]{1,3})\s?-?(\d{3,4})\b""")
    private val issuers = listOf(
        "HDFC ERGO", "ICICI Lombard", "Bajaj Allianz", "Tata AIG", "Star Health", "Niva Bupa", "Care Health", "Acko", "Digit",
        "New India Assurance", "United India", "Oriental", "National Insurance", "LIC", "Max Life", "SBI General", "Reliance General",
        "Apple", "Samsung", "Sony", "LG", "Dyson", "Bosch", "Croma", "Reliance Digital",
    )

    /** A nicer name than the file's: the kind of document plus a plate number, issuer or brand when the text has one. */
    fun title(what: String, text: String, fileName: String): String {
        val t = text.lowercase(Locale.ROOT)
        val kind = when (what) {
            "Insurance" -> when {
                "motor" in t || "vehicle" in t || "car " in t || "two wheeler" in t || "bike" in t -> if ("two wheeler" in t || "bike" in t) "Bike insurance" else "Car insurance"
                "health" in t || "mediclaim" in t -> "Health insurance"
                "life" in t || "term plan" in t -> "Life insurance"
                "travel" in t -> "Travel insurance"
                else -> "Insurance"
            }
            "Licence" -> if ("driving" in t) "Driving licence" else "Licence"
            else -> what
        }
        val detail = plate.find(text.uppercase(Locale.ROOT))?.let { m -> m.groupValues.drop(1).joinToString("") }
            ?: issuers.firstOrNull { Regex("\\b${Regex.escape(it.lowercase(Locale.ROOT))}\\b").containsMatchIn(t) }
            ?: fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim().take(28).takeIf { it.isNotBlank() && !it.matches(Regex("(?i)(img|screenshot|doc|scan|pdf)?[\\s\\d]*")) }
        return if (detail != null) "$kind · $detail" else kind
    }

    /**
     * Documents ending between yesterday and two years out that aren't already an expiry (same end date within 3
     * days and the same kind of name). One per kind and date.
     */
    fun finds(files: List<PhoneFile>, existing: List<KeepReminder>, now: Long): List<Find> {
        val have = existing.filter { it.kind == com.keepsakeai.app.expiry.Expiries.KIND }
        return PhoneCare.expiring(files, now)
            .filter { it.endsAt in (now - DAY)..(now + 730 * DAY) && it.what != "Subscription" }
            .map { e -> Find(e.file.uri, title(e.what, e.file.text.orEmpty(), e.file.name), e.endsAt, e.what) }
            .filterNot { f ->
                val detail = f.title.substringAfter("· ", "")
                have.any { r ->
                    kotlin.math.abs(r.atMillis - f.endsAt) < 3 * DAY &&
                        (r.title.contains(f.what, true) || r.title.contains(f.title.substringBefore(" ·"), true) || (detail.isNotBlank() && r.title.contains(detail, true)))
                }
            }
            .distinctBy { it.title.lowercase(Locale.ROOT) + (it.endsAt / DAY) }
            .take(8)
    }
}
