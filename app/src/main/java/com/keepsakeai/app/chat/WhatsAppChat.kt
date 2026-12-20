package com.keepsakeai.app.chat

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/**
 * Reads a chat exported from WhatsApp ("Export chat → Without media") and keeps only what's worth a card: plans,
 * dates and times, addresses and map links, bookings, birthdays, with a line either side for context. Pure and
 * unit-tested; only the picked lines go to the AI.
 */
object WhatsAppChat {
    data class Message(val at: LocalDateTime, val sender: String, val text: String)

    private val android = Regex("""^(\d{1,2})/(\d{1,2})/(\d{2,4}),?\s+(\d{1,2}):(\d{2})(?::\d{2})?[\s\u202f]*([ap]\.?\s?m\.?)?\s+-\s+([^:]{1,40}?):\s(.*)$""", RegexOption.IGNORE_CASE)
    private val ios = Regex("""^\u200e?\[(\d{1,2})/(\d{1,2})/(\d{2,4}),\s+(\d{1,2}):(\d{2})(?::\d{2})?[\s\u202f]*([ap]\.?\s?m\.?)?]\s+([^:]{1,40}?):\s(.*)$""", RegexOption.IGNORE_CASE)
    private val noise = Regex("""(?i)^(<media omitted>|this message was deleted|you deleted this message|null|<this message was edited>|\u200e?(image|video|audio|sticker|gif|document) omitted)$""")

    fun looksLike(text: String): Boolean = text.lineSequence().take(40).count { android.matches(it.trim()) || ios.matches(it.trim()) } >= 3

    fun parse(text: String): List<Message> {
        data class Raw(val a: Int, val b: Int, val y: Int, val h: Int, val m: Int, val ampm: String?, val sender: String, val text: StringBuilder)
        val raws = mutableListOf<Raw>()
        text.lineSequence().forEach { line ->
            val l = line.trimEnd()
            val m = android.matchEntire(l.trim()) ?: ios.matchEntire(l.trim())
            if (m != null) {
                val g = m.groupValues
                raws += Raw(g[1].toInt(), g[2].toInt(), g[3].toInt().let { if (it < 100) 2000 + it else it }, g[4].toInt(), g[5].toInt(),
                    g[6].ifBlank { null }, g[7].trim(), StringBuilder(g[8]))
            } else if (raws.isNotEmpty() && l.isNotBlank()) raws.last().text.append('\n').append(l.trim())
        }
        // Day first (India) unless the second number goes past 12 somewhere.
        val monthFirst = raws.any { it.b > 12 } && raws.none { it.a > 12 }
        return raws.mapNotNull { r ->
            val (d, mo) = if (monthFirst) r.b to r.a else r.a to r.b
            val pm = r.ampm?.lowercase(Locale.ROOT)?.startsWith("p") == true
            val am = r.ampm?.lowercase(Locale.ROOT)?.startsWith("a") == true
            val hour = when { pm && r.h < 12 -> r.h + 12; am && r.h == 12 -> 0; else -> r.h }
            val at = runCatching { LocalDateTime.of(LocalDate.of(r.y, mo, d), LocalTime.of(hour % 24, r.m)) }.getOrNull() ?: return@mapNotNull null
            val t = r.text.toString().trim()
            if (t.isBlank() || noise.matches(t)) null else Message(at, r.sender, t)
        }
    }

    private val worth = Regex(
        """(?i)\b(let'?s|shall we|plan|meet|catch up|booked|booking|tickets?|reservation|reserve|address|location|pin ?code|landmark|""" +
            """tomorrow|tonight|today|this (weekend|week)|next (week|month)|monday|tuesday|wednesday|thursday|friday|saturday|sunday|""" +
            """birthday|anniversary|wedding|party|dinner|lunch|trip|flight|train|check[- ]?in|deadline|due|remind|don'?t forget|buy|order|""" +
            """jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sep(t|tember)?|oct(ober)?|nov(ember)?|dec(ember)?)\b|""" +
            """maps\.app\.goo\.gl|goo\.gl/maps|google\.[a-z.]+/maps|\b\d{1,2}[:.]\d{2}\s?(am|pm)\b|\b\d{1,2}\s?(am|pm)\b|\b\d{6}\b"""
    )

    /** What's worth keeping from the last [days] days: matching messages with one either side, at most [maxChars]. */
    fun pick(messages: List<Message>, now: LocalDateTime, days: Long = 120, maxChars: Int = 7000): List<Message> {
        val recent = messages.filter { it.at.isAfter(now.minusDays(days)) }
        val keep = sortedSetOf<Int>()
        recent.forEachIndexed { i, m -> if (worth.containsMatchIn(m.text)) { keep += (i - 1).coerceAtLeast(0); keep += i; keep += (i + 1).coerceAtMost(recent.lastIndex) } }
        val picked = keep.map { recent[it] }
        // Newest matter most: drop the oldest until it fits.
        var total = 0
        return picked.reversed().takeWhile { total += it.text.length + 30; total <= maxChars }.reversed()
    }

    /** Who the chat is with, from the file name or subject ("WhatsApp Chat with Ravi.txt"). */
    fun chatName(label: String?): String? = label?.let { Regex("""(?i)whatsapp chat (?:with|-)\s*(.+?)(?:\.txt|\.zip)?$""").find(it.trim())?.groupValues?.get(1)?.trim() }

    fun text(name: String?, picked: List<Message>): String = buildString {
        append("WhatsApp chat").append(name?.let { " with $it" } ?: "").append(": plans and details\n\n")
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
        picked.forEach { append('[').append(it.at.format(fmt)).append("] ").append(it.sender).append(": ").append(it.text).append('\n') }
    }

    const val HINT = "This is an excerpt of a WhatsApp chat the user exported. Title the card \"Chat with <name>: plans & details\" " +
        "(name from the first line). Summarise what's planned or agreed (what, when with full dates worked out from the message dates, where with " +
        "addresses or map links), things to buy, book or do, birthdays and other dates, and who said what. Pull out to-dos, reminders and intents " +
        "only for things still ahead of today. Ignore small talk."

}
