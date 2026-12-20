package com.keepsakeai.app.feed

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** A search you keep: "Bangalore cafés I loved", "things to buy". Opening it runs the search again, so it stays up to date. */
data class Board(val id: Long, val name: String, val query: String, val createdAt: Long = System.currentTimeMillis())

/** Pure rules for boards, unit-tested. */
object BoardRules {
    /** A tidy name from the search: trimmed, first letter up, at most 32 characters. */
    fun nameFor(query: String): String {
        val q = query.trim().replace(Regex("\\s+"), " ")
        val n = q.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ENGLISH) else it.toString() }
        return if (n.length <= 32) n else n.take(31).trimEnd() + "…"
    }

    fun same(a: String, b: String) = a.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ") == b.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    /** Adds a board unless one with the same search exists; newest first, at most 12. */
    fun add(list: List<Board>, query: String, now: Long): List<Board> {
        if (query.isBlank() || list.any { same(it.query, query) }) return list
        return (listOf(Board(now, nameFor(query), query.trim(), now)) + list).take(12)
    }
}

class BoardStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("boards", Context.MODE_PRIVATE)

    fun all(): List<Board> = runCatching {
        val a = JSONArray(prefs.getString("list", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { Board(it.getLong("id"), it.getString("name"), it.getString("q"), it.optLong("at")) } }
    }.getOrDefault(emptyList())

    private fun save(list: List<Board>) = prefs.edit().putString("list", JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("q", it.query).put("at", it.createdAt)) }
    }.toString()).apply()

    fun add(query: String) = save(BoardRules.add(all(), query, System.currentTimeMillis()))
    fun remove(id: Long) = save(all().filterNot { it.id == id })
    fun rename(id: Long, name: String) = save(all().map { if (it.id == id) it.copy(name = name.trim().take(32).ifBlank { it.name }) else it })
}
