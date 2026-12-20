package com.keepsakeai.app.share

/** Turns a card's markdown into clean lines for a picture: no #, **, links or trove's own markers. Pure and unit-tested. */
object ShareText {
    data class Line(val text: String, val heading: Boolean = false, val bullet: Boolean = false)

    private val marker = Regex("""\[\[\s*[a-z_]+\s*:\s*([^\]\[]*?)\s*]]""", RegexOption.IGNORE_CASE)
    private val link = Regex("""\[([^\]]+)]\((https?://[^)]+)\)""")
    private val bareUrl = Regex("""https?://\S+""")

    fun clean(s: String): String = s
        .replace(marker) { it.groupValues[1].substringBefore("|").trim() }
        .replace(link) { it.groupValues[1] }
        .replace(bareUrl, "")
        .replace("**", "").replace("__", "").replace("`", "")
        .replace(Regex("\\s+"), " ").trim()

    fun lines(body: String, max: Int = 26): List<Line> {
        val out = mutableListOf<Line>()
        body.lineSequence().forEach { raw ->
            val t = raw.trim()
            if (t.isEmpty()) { if (out.isNotEmpty() && out.last().text.isNotEmpty()) out += Line(""); return@forEach }
            if (t.startsWith("*Places from") || t.startsWith("📍 places") || t.equals("---")) return@forEach
            val heading = t.startsWith("#")
            val bullet = Regex("^([-*•]|\\d+[.)])\\s+").containsMatchIn(t)
            val text = clean(t.trimStart('#').replaceFirst(Regex("^([-*•]|\\d+[.)])\\s+"), ""))
            if (text.isNotEmpty()) out += Line(text, heading, bullet)
        }
        while (out.lastOrNull()?.text?.isEmpty() == true) out.removeAt(out.lastIndex)
        return if (out.size > max) out.take(max - 1) + Line("…") else out
    }
}
