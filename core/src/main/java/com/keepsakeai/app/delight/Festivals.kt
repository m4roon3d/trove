package com.keepsakeai.app.delight

import java.time.LocalDate
import java.time.MonthDay

/**
 * Festivals trove dresses up for, a few days around each. Fixed-date ones repeat every year; lunar ones are listed
 * per year (Diwali, Holi, Ganesh Chaturthi, Sankranti move) and need adding each year.
 */
object Festivals {
    enum class Kind { DIWALI, CHRISTMAS, NEW_YEAR, SANKRANTI, HOLI, GANESHA, MONSOON }

    data class Festival(val kind: Kind, val name: String, val greeting: String, val from: LocalDate, val to: LocalDate)

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    /** Lunar-calendar festivals by year (dates for India). */
    private val lunar = listOf(
        Festival(Kind.DIWALI, "Diwali", "Happy Diwali", d(2026, 11, 5), d(2026, 11, 10)),
        Festival(Kind.SANKRANTI, "Sankranti", "Happy Sankranti and Pongal", d(2027, 1, 13), d(2027, 1, 16)),
        Festival(Kind.HOLI, "Holi", "Happy Holi", d(2027, 3, 20), d(2027, 3, 23)),
        Festival(Kind.GANESHA, "Ganesh Chaturthi", "Happy Ganesh Chaturthi", d(2027, 9, 3), d(2027, 9, 6)),
        Festival(Kind.DIWALI, "Diwali", "Happy Diwali", d(2027, 10, 26), d(2027, 10, 31)),
    )

    /** Every year on the same dates. */
    private fun fixed(year: Int) = listOf(
        Festival(Kind.CHRISTMAS, "Christmas", "Merry Christmas", d(year, 12, 20), d(year, 12, 26)),
        Festival(Kind.NEW_YEAR, "New Year", "Happy New Year", d(year, 12, 31), d(year + 1, 1, 1)),
        Festival(Kind.NEW_YEAR, "New Year", "Happy New Year", d(year - 1, 12, 31), d(year, 1, 1)),
    )

    private val monsoonFrom = MonthDay.of(6, 10)
    private val monsoonTo = MonthDay.of(9, 15)

    /** What's on today: a festival first, else the monsoon season, else nothing. */
    fun today(date: LocalDate = LocalDate.now()): Festival? =
        (lunar + fixed(date.year)).firstOrNull { !date.isBefore(it.from) && !date.isAfter(it.to) }
            ?: MonthDay.from(date).takeIf { !it.isBefore(monsoonFrom) && !it.isAfter(monsoonTo) }?.let {
                Festival(Kind.MONSOON, "Monsoon", "", d(date.year, 6, 10), d(date.year, 9, 15))
            }

    /** Next festival after [date], for "coming up" (lunar ones only listed while known). */
    fun next(date: LocalDate = LocalDate.now()): Festival? =
        (lunar + fixed(date.year) + fixed(date.year + 1)).filter { it.from.isAfter(date) }.minByOrNull { it.from }

    /** The next festival a phrase names ("Diwali shopping", "Pongal at home"), for a date when none was given. */
    fun nextNamed(text: String, date: LocalDate = LocalDate.now()): Festival? {
        val t = text.lowercase()
        val kind = when {
            "diwali" in t || "deepavali" in t -> Kind.DIWALI
            "pongal" in t || "sankranti" in t -> Kind.SANKRANTI
            "holi" in t -> Kind.HOLI
            "ganesh" in t || "ganapati" in t || "vinayaka" in t -> Kind.GANESHA
            "christmas" in t || "xmas" in t -> Kind.CHRISTMAS
            "new year" in t -> Kind.NEW_YEAR
            else -> return null
        }
        return (lunar + fixed(date.year) + fixed(date.year + 1)).filter { it.kind == kind && !it.to.isBefore(date) }.minByOrNull { it.from }
    }
}
