package com.keepsakeai.app.capture

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Photos and videos shared together. They usually come from one outing, so they should share one place:
 * each photo's own GPS (or the lack of it) otherwise gives each card a different neighbourhood or venue.
 */
object MediaBatch {
    /** Close enough to be the same spot (a restaurant and its car park). */
    const val SAME_SPOT_M = 400.0
    /** A photo with no GPS taken this close in time to the located one is from the same outing. */
    const val SAME_OUTING_MS = 3L * 60 * 60 * 1000

    fun metres(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(bLat - aLat)
        val dLng = Math.toRadians(bLng - aLng)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }

    /** The batch's place: the earliest-taken item that has GPS. */
    fun groupSpot(tags: List<GeoTag?>): GeoTag? =
        tags.filterNotNull().filter { it.hasLocation }.minByOrNull { it.takenAt ?: Long.MAX_VALUE }

    /** Does this item belong to the group's outing (and so take the group's place)? */
    fun sameOuting(tag: GeoTag?, group: GeoTag): Boolean {
        if (!group.hasLocation) return false
        if (tag?.hasLocation == true) return metres(tag.lat!!, tag.lng!!, group.lat!!, group.lng!!) <= SAME_SPOT_M
        val a = tag?.takenAt ?: return true // no GPS and no time (forwarded): shared with the rest, so assume so
        val b = group.takenAt ?: return true
        return kotlin.math.abs(a - b) <= SAME_OUTING_MS
    }

    /** The place this item should be saved with: the group's, when it's from the same outing, keeping its own time. */
    fun placeFor(tag: GeoTag?, group: GeoTag?): GeoTag? =
        if (group != null && sameOuting(tag, group)) group.copy(takenAt = tag?.takenAt ?: group.takenAt) else tag

    /** What Gemini reads for a set saved as one card. */
    fun albumText(texts: List<String>, videos: Int): String {
        val photos = texts.size - videos
        val what = listOfNotNull(
            photos.takeIf { it > 0 }?.let { "$it photo${if (it > 1) "s" else ""}" },
            videos.takeIf { it > 0 }?.let { "$it video${if (it > 1) "s" else ""}" }
        ).joinToString(" and ")
        return buildString {
            append("Album: $what shared together.\n")
            texts.forEachIndexed { i, t -> append("\nItem ${i + 1}: ").append(t.trim().take(600).ifBlank { "(no text)" }) }
        }
    }

    const val ALBUM_HINT = "These photos and videos were shared together as one album, shown to you as one collage " +
        "(videos as three frames each). Write ONE title and summary for the whole set: the occasion, the place and " +
        "what's in it. If one of them is a bill or receipt, still report that expense."

    fun followHint(firstTitle: String) =
        "This was shared together with other photos from the same outing; the first was saved as \"$firstTitle\". " +
            "Use the same place or venue name when it fits."
}
