package com.keepsakeai.app.finance

import java.time.LocalDate
import java.time.Month
import java.util.Locale

/**
 * A credit card statement message: "Total Amount Due INR 45,701.06, Minimum Amount Due INR 2,290.00,
 * Due Date 15-12-26 for your Axis Bank Credit Card XX3092". Pure, unit-tested.
 */
object CardStatement {
    data class Statement(val card: String?, val totalDue: Double, val minDue: Double?, val dueDate: LocalDate)

    private val amount = """(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private val total = Regex("""(?:total\s*(?:amount|amt)?\s*due|total\s*outstanding|statement\s*(?:amount|balance)|amount\s*due|amt\s*due)\s*(?:is|of|:|-)?\s*$amount""", RegexOption.IGNORE_CASE)
    private val minimum = Regex("""(?:min(?:imum)?\.?\s*(?:amount|amt)?\s*due)\s*(?:is|of|:|-)?\s*$amount""", RegexOption.IGNORE_CASE)
    private val dueWords = Regex("""(?:due\s*date|due\s*on|due\s*by|pay\s*by|payment\s*due\s*(?:date|on|by)?|by)\s*(?:is|:|-)?\s*""", RegexOption.IGNORE_CASE)

    fun parse(body: String, today: LocalDate): Statement? {
        val lower = body.lowercase(Locale.ROOT)
        if (!Regex("""credit\s*card|\bcard\b""").containsMatchIn(lower)) return null
        if (listOf("debited", "spent", "otp", "received", "credited", "thank you for your payment", "has been paid").any { it in lower }) return null
        // "Amount due" also sits inside "Minimum amount due": skip matches that follow "min".
        val totalDue = total.findAll(body).firstOrNull { m ->
            !body.substring(maxOf(0, m.range.first - 10), m.range.first).lowercase(Locale.ROOT).contains("min")
        }?.groupValues?.get(1)?.let { num(it) } ?: return null
        val min = minimum.find(body)?.groupValues?.get(1)?.let { num(it) }
        val due = dueWords.findAll(body).firstNotNullOfOrNull { m -> date(body.substring(m.range.last + 1).take(24), today) } ?: return null
        if (due.isBefore(today.minusDays(40)) || due.isAfter(today.plusDays(70))) return null
        val card = Regex("""(?:card|ending|xx|\*{2,})\s*(?:no\.?\s*)?(?:ending\s*(?:with|in)?\s*)?(?:x+|\*+)?\s*([0-9]{4})\b""", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)
        return Statement(card, totalDue, min, due)
    }

    private fun num(s: String) = s.replace(",", "").toDoubleOrNull()

    private fun month(s: String): Month? = Month.entries.firstOrNull { it.name.lowercase(Locale.ROOT).startsWith(s.lowercase(Locale.ROOT).take(3)) && s.length >= 3 }

    private fun year(y: Int, today: LocalDate) = if (y < 100) 2000 + y else y

    /** 15-12-26, 15/12/2026, 15-DEC-26, 15 Dec 2026, Dec 15, 2026 (day first). */
    fun date(s: String, today: LocalDate): LocalDate? {
        val t = s.trim()
        Regex("""^(\d{1,2})[-/.](\d{1,2})[-/.](\d{2,4})""").find(t)?.let { m ->
            val (d, mo, y) = m.destructured
            return runCatching { LocalDate.of(year(y.toInt(), today), mo.toInt(), d.toInt()) }.getOrNull()
        }
        Regex("""^(\d{1,2})(?:st|nd|rd|th)?[-\s]([a-zA-Z]{3,9})[-,\s]+(\d{2,4})""").find(t)?.let { m ->
            val (d, mo, y) = m.destructured
            val mm = month(mo) ?: return null
            return runCatching { LocalDate.of(year(y.toInt(), today), mm, d.toInt()) }.getOrNull()
        }
        Regex("""^([a-zA-Z]{3,9})\s+(\d{1,2}),?\s+(\d{4})""").find(t)?.let { m ->
            val (mo, d, y) = m.destructured
            val mm = month(mo) ?: return null
            return runCatching { LocalDate.of(y.toInt(), mm, d.toInt()) }.getOrNull()
        }
        return null
    }
}
