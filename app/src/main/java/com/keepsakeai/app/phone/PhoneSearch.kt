package com.keepsakeai.app.phone

import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.util.Locale

/**
 * Searching the phone: "screenshots from Kodaikanal", "car insurance pdf", "videos last diwali", "december 2024".
 * Words that name a kind (photo, video, pdf, screenshot) or a time (a month, a year, "last week") filter;
 * the rest must turn up in the file's place, name, folder or the text read from it. Pure, unit-tested.
 */
object PhoneSearch {
    data class Hit(val file: PhoneFile, val score: Double, val why: String)

    data class Parsed(
        val words: List<String>,
        val kinds: Set<String>,
        val screenshots: Boolean,
        val range: LongRange?,
    )

    private val stop = setOf(
        "my", "the", "a", "an", "of", "in", "at", "on", "from", "for", "with", "and", "to", "me", "show", "find", "where", "is",
        "that", "this", "all", "any", "some", "i", "took", "taken", "saved", "file", "files", "phone",
    )
    private val kindWords = mapOf(
        "photo" to "photo", "photos" to "photo", "pic" to "photo", "pics" to "photo", "picture" to "photo", "pictures" to "photo",
        "image" to "photo", "images" to "photo", "selfie" to "photo", "selfies" to "photo",
        "video" to "video", "videos" to "video", "clip" to "video", "clips" to "video",
        "song" to "audio", "songs" to "audio", "audio" to "audio", "recording" to "audio", "recordings" to "audio", "voice" to "audio",
        "pdf" to "doc", "pdfs" to "doc", "document" to "doc", "documents" to "doc", "doc" to "doc", "docs" to "doc",
    )

    private val festivalWords = setOf("diwali", "deepavali", "pongal", "sankranti", "holi", "ganesh", "ganapati", "christmas", "xmas")

    fun parse(query: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Parsed {
        val raw = query.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(Regex("\\s+")).filter { it.isNotBlank() }
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun span(from: LocalDate, toExcl: LocalDate) = from.atStartOfDay(zone).toInstant().toEpochMilli() until toExcl.atStartOfDay(zone).toInstant().toEpochMilli()

        val words = mutableListOf<String>()
        val kinds = mutableSetOf<String>()
        var shots = false
        var range: LongRange? = null
        var month: Month? = null
        var year: Int? = null
        var i = 0
        while (i < raw.size) {
            val w = raw[i]
            val next = raw.getOrNull(i + 1)
            when {
                w == "screenshot" || w == "screenshots" || w == "screengrab" -> shots = true
                w in kindWords -> kinds += kindWords.getValue(w)
                w == "today" -> range = span(today, today.plusDays(1))
                w == "yesterday" -> range = span(today.minusDays(1), today)
                (w == "last" || w == "this") && next in setOf("week", "month", "year") -> {
                    val last = w == "last"
                    range = when (next) {
                        "week" -> if (last) span(today.minusDays(14), today.minusDays(6)) else span(today.minusDays(6), today.plusDays(1))
                        "month" -> today.withDayOfMonth(1).let { s -> if (last) span(s.minusMonths(1), s) else span(s, s.plusMonths(1)) }
                        else -> today.withDayOfYear(1).let { s -> if (last) span(s.minusYears(1), s) else span(s, s.plusYears(1)) }
                    }
                    i++
                }
                monthOf(w) != null -> month = monthOf(w)
                // "last diwali": the most recent one that has started (lunar dates are listed in Festivals).
                w in festivalWords -> {
                    val f = com.keepsakeai.app.delight.Festivals.nextNamed(w, today.minusYears(1))
                    if (f != null && !f.from.isAfter(today)) range = span(f.from.minusDays(2), f.to.plusDays(3)) else words += w
                }
                w.length == 4 && w.toIntOrNull() in 2000..2100 -> year = w.toInt()
                w in stop || w == "last" || w == "this" -> {}
                else -> words += w
            }
            i++
        }
        if (month != null || year != null) {
            val y = year ?: today.year.let { if (month != null && month.value > today.monthValue) it - 1 else it }
            range = if (month != null) LocalDate.of(y, month, 1).let { span(it, it.plusMonths(1)) }
            else LocalDate.of(y, 1, 1).let { span(it, it.plusYears(1)) }
        }
        return Parsed(words, kinds, shots, range)
    }

    /** "december" or "dec" (and "sept"). */
    private fun monthOf(w: String): Month? = Month.entries.firstOrNull { m ->
        val full = m.name.lowercase(Locale.ROOT)
        w == full || w == full.take(3) || (m == Month.SEPTEMBER && w == "sept")
    }

    /** Best matches first. A query of only filters ("videos last month") lists everything that fits, newest first. */
    fun search(query: String, files: List<PhoneFile>, now: Long, zone: ZoneId = ZoneId.systemDefault(), limit: Int = 200): List<Hit> {
        if (query.isBlank()) return emptyList()
        val p = parse(query, now, zone)
        val pool = files.filter { f ->
            (p.kinds.isEmpty() || f.kind in p.kinds) &&
                (!p.screenshots || PhoneKinds.isScreenshot(f)) &&
                (p.range == null || f.takenAt in p.range)
        }
        if (p.words.isEmpty()) {
            if (p.kinds.isEmpty() && !p.screenshots && p.range == null) return emptyList()
            return pool.sortedByDescending { it.takenAt }.take(limit).map { Hit(it, 1.0, "") }
        }
        return pool.mapNotNull { f -> score(f, p.words) }
            .sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.file.takenAt })
            .take(limit)
    }

    private fun score(f: PhoneFile, words: List<String>): Hit? {
        val place = f.place.orEmpty().lowercase(Locale.ROOT)
        val name = f.name.lowercase(Locale.ROOT)
        val folder = f.folder.lowercase(Locale.ROOT)
        val text = f.text.orEmpty().lowercase(Locale.ROOT)
        val labels = f.labels.orEmpty()
        var score = 0.0
        var matched = 0
        var why = ""
        words.forEach { w ->
            val s = when {
                contains(place, w) -> { if (why.isEmpty()) why = f.place.orEmpty(); 3.0 }
                contains(labels, w) || (w.length > 3 && w.endsWith("s") && contains(labels, w.dropLast(1))) -> { if (why.isEmpty()) why = f.labels.orEmpty(); 2.5 }
                contains(name, w) -> 2.0
                contains(text, w) -> { if (why.isEmpty()) why = snippet(f.text.orEmpty(), w); 1.5 }
                contains(folder, w) -> 1.0
                else -> 0.0
            }
            if (s > 0) matched++
            score += s
        }
        // Every word should match; with three or more words, one miss is forgiven.
        val needed = if (words.size >= 3) words.size - 1 else words.size
        if (matched < needed) return null
        return Hit(f, score / words.size, why)
    }

    /** Whole word, or the start of one (so "insur" finds "insurance"; "car" doesn't find "scarf"). */
    private fun contains(hay: String, w: String): Boolean {
        if (hay.isEmpty()) return false
        var at = hay.indexOf(w)
        while (at >= 0) {
            if (at == 0 || !hay[at - 1].isLetterOrDigit()) return true
            at = hay.indexOf(w, at + 1)
        }
        return false
    }

    fun snippet(text: String, w: String): String {
        val flat = text.replace(Regex("\\s+"), " ")
        val at = flat.lowercase(Locale.ROOT).indexOf(w)
        if (at < 0) return flat.take(80)
        val from = (at - 30).coerceAtLeast(0)
        return (if (from > 0) "…" else "") + flat.substring(from, (at + 60).coerceAtMost(flat.length)).trim()
    }
}
