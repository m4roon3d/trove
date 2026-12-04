package com.keepsakeai.app.delight

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Things trove has noticed for you (a place nearby on your list, a film out today, today's trip plan). They wait in
 * Pilot under "new for you", and the Pilot button sparkles until you've looked.
 */
object NewForYou {
    data class Item(val at: Long, val title: String, val text: String, val memoryId: Long?)

    private const val PREFS = "new_for_you"
    private const val KEEP = 20

    /** How many you haven't seen. Compose reads this, so the button sparkles as soon as one arrives. */
    var unseen by mutableIntStateOf(0)
        private set

    fun load(context: Context) {
        unseen = prefs(context).getInt("unseen", 0)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<Item> = runCatching {
        val a = JSONArray(prefs(context).getString("items", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Item(o.getLong("at"), o.getString("title"), o.optString("text"), o.optLong("memory", 0L).takeIf { it > 0 })
        }
    }.getOrDefault(emptyList())

    fun add(context: Context, title: String, text: String, memoryId: Long? = null, now: Long = System.currentTimeMillis()) {
        val items = (listOf(Item(now, title, text, memoryId)) + all(context).filterNot { it.title == title && it.memoryId == memoryId }).take(KEEP)
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("at", it.at).put("title", it.title).put("text", it.text).put("memory", it.memoryId ?: 0L)) }
        val n = prefs(context).getInt("unseen", 0) + 1
        prefs(context).edit().putString("items", a.toString()).putInt("unseen", n).apply()
        android.os.Handler(android.os.Looper.getMainLooper()).post { unseen = n }
    }

    fun markSeen(context: Context) {
        prefs(context).edit().putInt("unseen", 0).apply()
        unseen = 0
    }

    fun clear(context: Context) {
        prefs(context).edit().remove("items").putInt("unseen", 0).apply()
        unseen = 0
    }
}
