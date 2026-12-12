package com.keepsakeai.app.ai

import org.json.JSONObject

/** Google Maps places that grounded an answer, shown under it with Google Maps credited. */
object MapsSources {
    data class Place(val title: String, val uri: String)

    fun places(candidate: JSONObject): List<Place> {
        val chunks = candidate.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks") ?: return emptyList()
        val out = mutableListOf<Place>()
        for (i in 0 until chunks.length()) {
            val m = chunks.optJSONObject(i)?.optJSONObject("maps") ?: continue
            val title = m.optString("title").trim()
            val uri = m.optString("uri").trim()
            if (title.isNotBlank() && uri.startsWith("http") && out.none { it.uri == uri || it.title.equals(title, true) }) out += Place(title, uri)
        }
        return out.take(6)
    }

    /** A markdown line of place links, or "" when there are none. */
    fun line(places: List<Place>): String =
        if (places.isEmpty()) ""
        else "\n\n📍 " + places.joinToString(" · ") { "[${it.title.replace("[", "(").replace("]", ")")}](${it.uri})" } + "\n*Places from Google Maps*"
}
