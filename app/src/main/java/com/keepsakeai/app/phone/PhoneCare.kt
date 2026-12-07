package com.keepsakeai.app.phone

import java.util.Locale

/**
 * Looking after the phone's files. Pure rules, unit-tested; the screens and the bin requests live elsewhere.
 * - [atRisk]: important things that only live in a chat app's media folder (tickets, bills, IDs, warranties).
 * - [tidy]: what you might clear: copies, bursts, blurry shots, greeting forwards, big old downloads and videos.
 */
object PhoneCare {

    data class AtRisk(val file: PhoneFile, val what: String)

    /** Tickets, bills, IDs and the like that only came through WhatsApp or Telegram, which can clear them to save space. */
    fun atRisk(files: List<PhoneFile>): List<AtRisk> = files.filter { PhoneKinds.fromChatApp(it) }.mapNotNull { f ->
        val t = (f.text.orEmpty() + " " + f.name).lowercase(Locale.ROOT)
        fun any(vararg w: String) = w.any { it in t }
        val what = when {
            any("pnr", "boarding pass", "e-ticket", "booking id", "irctc") -> "ticket"
            any("warranty", "guarantee card") -> "warranty"
            any("policy no", "policy number", "insurance", "premium") -> "insurance"
            any("invoice", "receipt", "bill no", "tax invoice") -> "bill"
            any("aadhaar", "aadhar", "passport", "driving licence", "driving license", "permanent account number", "voter id") -> "ID"
            any("prescription", "lab report", "discharge summary", "rx ") -> "medical"
            any("agreement", "lease", "rental", "offer letter", "payslip", "salary slip") -> "document"
            f.kind == "doc" && f.name.endsWith(".pdf", true) -> "PDF"
            else -> null
        }
        what?.let { AtRisk(f, it) }
    }.sortedByDescending { it.file.takenAt }

    enum class TidyKind(val title: String, val note: String) {
        COPIES("Exact copies", "The same picture saved more than once"),
        BURSTS("Similar shots", "Taken seconds apart; the sharpest is kept"),
        BLURRY("Blurry photos", "Shaky or out of focus"),
        FORWARDS("Greeting forwards", "Good-morning and festival images from chats"),
        BIG_VIDEOS("Big old videos", "Over 300 MB and more than six months old"),
        OLD_DOWNLOADS("Big old downloads", "Over 25 MB and untouched for three months"),
    }

    /** A set to clear: [keep] stays (shown for comparison), [clear] are the suggestions. */
    data class TidyGroup(val kind: TidyKind, val keep: List<PhoneFile>, val clear: List<PhoneFile>) {
        val bytes get() = clear.sumOf { it.size }
    }

    private const val BURST_MS = 90_000L
    private const val SAME_BITS = 4
    private const val SIMILAR_BITS = 10
    private const val BLURRY_BELOW = 45f
    private const val MB = 1024L * 1024

    fun tidy(files: List<PhoneFile>, now: Long): List<TidyGroup> {
        val photos = files.filter { it.kind == "photo" && it.source == "media" }
        val out = mutableListOf<TidyGroup>()
        val used = HashSet<String>()

        // Exact copies: same size and (nearly) the same picture. Keep the oldest, which is usually the original.
        photos.filter { it.hash != null }.groupBy { it.size }.values.filter { it.size > 1 }.forEach { sameSize ->
            val left = sameSize.sortedBy { it.takenAt }.toMutableList()
            while (left.size > 1) {
                val first = left.removeAt(0)
                val twins = left.filter { ImageSignals.distance(it.hash!!, first.hash!!) <= SAME_BITS }
                if (twins.isNotEmpty()) {
                    out += TidyGroup(TidyKind.COPIES, listOf(first), twins)
                    used += first.uri; twins.forEach { used += it.uri }
                    left.removeAll(twins.toSet())
                }
            }
        }

        // Bursts: camera shots seconds apart that look alike. Keep the sharpest.
        val cam = photos.filter { PhoneKinds.fromCamera(it) && it.hash != null && it.uri !in used }.sortedBy { it.takenAt }
        var i = 0
        while (i < cam.size) {
            val run = mutableListOf(cam[i])
            var j = i + 1
            while (j < cam.size && cam[j].takenAt - run.last().takenAt <= BURST_MS &&
                ImageSignals.distance(cam[j].hash!!, run.last().hash!!) <= SIMILAR_BITS) { run += cam[j]; j++ }
            if (run.size > 1) {
                val best = run.maxBy { it.sharpness ?: 0f }
                out += TidyGroup(TidyKind.BURSTS, listOf(best), run - best)
                run.forEach { used += it.uri }
            }
            i = j
        }

        // Blurry camera photos (not already in a burst).
        photos.filter { PhoneKinds.fromCamera(it) && it.uri !in used && (it.sharpness ?: Float.MAX_VALUE) < BLURRY_BELOW }
            .sortedByDescending { it.takenAt }.takeIf { it.isNotEmpty() }?.let { out += TidyGroup(TidyKind.BLURRY, emptyList(), it) }

        // Greeting forwards from chats.
        photos.filter { PhoneKinds.fromChatApp(it) && it.uri !in used && isGreeting(it.text.orEmpty()) }
            .sortedByDescending { it.takenAt }.takeIf { it.isNotEmpty() }?.let { out += TidyGroup(TidyKind.FORWARDS, emptyList(), it) }

        // Big old videos.
        files.filter { it.kind == "video" && it.source == "media" && it.size > 300 * MB && now - it.takenAt > 180L * 86_400_000 }
            .sortedByDescending { it.size }.takeIf { it.isNotEmpty() }?.let { out += TidyGroup(TidyKind.BIG_VIDEOS, emptyList(), it) }

        // Big downloads untouched for three months.
        files.filter { PhoneKinds.isDownload(it) && it.kind != "photo" && it.size > 25 * MB && now - it.modifiedAt > 90L * 86_400_000 }
            .sortedByDescending { it.size }.takeIf { it.isNotEmpty() }?.let { out += TidyGroup(TidyKind.OLD_DOWNLOADS, emptyList(), it) }

        return out
    }

    private val greeting = Regex(
        "\\b(good\\s*morning|good\\s*night|good\\s*evening|gud\\s*mrng|have\\s+a\\s+(nice|great|blessed)\\s+day|" +
            "happy\\s+(sunday|monday|tuesday|wednesday|thursday|friday|saturday|diwali|holi|pongal|new\\s*year|independence\\s*day)|" +
            "shubh|subh|suprabhat|jai\\s+shri|blessings|sweet\\s+dreams)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isGreeting(text: String) = greeting.containsMatchIn(text)

    /** Only gallery items can go to the phone's bin; files in picked folders are opened in their own app instead. */
    fun canBin(f: PhoneFile) = f.source == "media"
}
