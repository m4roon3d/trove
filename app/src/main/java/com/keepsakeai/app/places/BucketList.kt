package com.keepsakeai.app.places

import android.content.Context
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.cover.CoverPhotos
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.notify.Notifier
import java.util.Calendar

/**
 * Your bucket list: places to try ("to try") and things to watch ("to watch") that you haven't ticked off yet.
 * Places nudge you when you're close by (geofences, see PlaceAlerts); things to watch get a Friday-evening nudge.
 */
object BucketList {
    const val TO_TRY = "to try"
    const val TO_WATCH = "to watch"
    const val DONE = "ticked off"
    const val FENCE_PREFIX = "try:"

    /** Kinds of places to try; each becomes a tag on the card. */
    val KINDS = setOf("food", "cafe", "bar", "theatre", "music", "comedy", "museum", "outdoors", "shopping", "activity", "wellness", "temple")

    /** The nudge's second line, by what kind of place it is. */
    fun nudgeLine(m: MemoryEntity): String = when (tags(m).firstOrNull { it in KINDS }) {
        "food" -> "On your list to try. Hungry?"
        "cafe" -> "On your list to try. Coffee break?"
        "bar" -> "On your list to try. Fancy a drink?"
        "theatre", "music", "comedy" -> "On your list. Worth checking what's on tonight?"
        "museum" -> "On your list to visit. Got an hour?"
        "outdoors" -> "On your list. Nice spot for a walk?"
        "shopping" -> "On your list. Pop in while you're here?"
        "activity" -> "On your list to try. Up for it today?"
        "wellness" -> "On your list. Treat yourself?"
        "temple" -> "On your list to visit. You're close by."
        else -> "It's on your bucket list. Fancy ticking it off today?"
    }

    /** Don't nag about the same place more than once every few days (it might be on your way home). */
    const val COOLDOWN_MS = 3L * 24 * 60 * 60 * 1000

    private fun tags(m: MemoryEntity) = m.tagsCsv.split(",").map { it.trim().lowercase() }.toSet()

    fun isDone(m: MemoryEntity) = DONE in tags(m)
    fun isPlace(m: MemoryEntity) = TO_TRY in tags(m) && !isDone(m)
    fun isWatch(m: MemoryEntity) = TO_WATCH in tags(m) && !isDone(m)
    fun canTickOff(m: MemoryEntity) = (TO_TRY in tags(m) || TO_WATCH in tags(m))

    private val spotLine = Regex("""(?m)^Spot: (-?\d+(?:\.\d+)?), (-?\d+(?:\.\d+)?)(?: \((.*)\))?$""")
    private val legacyLine = Regex("""(?m)^Location: (-?\d+(?:\.\d+)?), (-?\d+(?:\.\d+)?) \(near (.*)\)$""")

    /**
     * Where the place itself is (not where you were when you saved it). A "Spot:" line, or an older card's
     * Location line only when it names the place.
     */
    fun spot(m: MemoryEntity): Pair<Double, Double>? {
        spotLine.find(m.rawContent)?.let { return it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }
        val name = CoverPhotos.subject(m) ?: return null
        val legacy = legacyLine.find(m.rawContent) ?: return null
        return if (legacy.groupValues[3].trim().equals(name.trim(), true)) legacy.groupValues[1].toDouble() to legacy.groupValues[2].toDouble() else null
    }

    fun withSpot(raw: String, lat: Double, lng: Double, label: String): String {
        val line = String.format(java.util.Locale.US, "Spot: %.5f, %.5f (%s)", lat, lng, label.replace(Regex("[()\\n]"), " ").trim())
        return if (spotLine.containsMatchIn(raw)) raw.replace(spotLine, line) else raw.trimEnd() + "\n\n" + line
    }

    /** Places that can be watched for: on the list and with the place's own coordinates. */
    fun placesToWatch(all: List<MemoryEntity>): List<MemoryEntity> = all.filter { isPlace(it) && spot(it) != null }

    fun withDone(m: MemoryEntity, done: Boolean): MemoryEntity {
        val t = m.tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() && !it.equals(DONE, true) }
        return m.copy(tagsCsv = (if (done) t + DONE else t).joinToString(","))
    }

    fun name(m: MemoryEntity): String = CoverPhotos.subject(m) ?: m.title

    fun dueForNudge(last: Long?, now: Long) = last == null || now - last >= COOLDOWN_MS

    /** Friday from 5 pm, or Saturday before noon if the phone slept. */
    fun weekendWindow(cal: Calendar): Boolean {
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return (dow == Calendar.FRIDAY && hour >= 17) || (dow == Calendar.SATURDAY && hour < 12)
    }

    /** The one to suggest this weekend: the one nudged longest ago (or never), oldest saved first. */
    fun weekendPick(watch: List<MemoryEntity>, lastNudged: (Long) -> Long?): MemoryEntity? =
        watch.filter { isWatch(it) }.minWithOrNull(compareBy<MemoryEntity> { lastNudged(it.id) ?: 0L }.thenBy { it.createdAt })

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("bucket_nudges", Context.MODE_PRIVATE)
    fun lastNudged(context: Context, id: Long): Long? = prefs(context).getLong("m$id", 0L).takeIf { it > 0 }
    fun markNudged(context: Context, id: Long, now: Long = System.currentTimeMillis()) = prefs(context).edit().putLong("m$id", now).apply()

    /** Called when a geofence fires: "You're near Third Wave Coffee — it's on your bucket list". */
    suspend fun nudgeNear(app: MindSpaceApp, memoryId: Long) {
        val m = app.database.dao().getRecentMemories(2000).firstOrNull { it.id == memoryId } ?: return
        if (!isPlace(m)) return
        val now = System.currentTimeMillis()
        if (!dueForNudge(lastNudged(app, m.id), now)) return
        markNudged(app, m.id, now)
        Notifier.show(
            app, Notifier.REMINDERS, ("bucket" + m.id).hashCode(),
            "You're near ${name(m)}", nudgeLine(m), openMemoryId = m.id
        )
        com.keepsakeai.app.delight.NewForYou.add(app, "You were near ${name(m)}", nudgeLine(m), m.id)
    }

    /** Friday evening: one thing from the watch list. Once a week. */
    suspend fun weekendWatchNudge(app: MindSpaceApp) {
        val cal = Calendar.getInstance()
        if (!weekendWindow(cal)) return
        val week = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.WEEK_OF_YEAR)}"
        val p = prefs(app)
        if (p.getString("weekend", null) == week) return
        val pick = weekendPick(app.database.dao().getRecentMemories(2000)) { lastNudged(app, it) } ?: return
        p.edit().putString("weekend", week).apply()
        markNudged(app, pick.id)
        Notifier.show(
            app, Notifier.REMINDERS, "bucket-weekend".hashCode(),
            "Weekend watch: ${name(pick)}", "From your bucket list. Tick it off when you've seen it.", openMemoryId = pick.id
        )
        com.keepsakeai.app.delight.NewForYou.add(app, "Weekend watch: ${name(pick)}", "From your bucket list", pick.id)
    }
}
