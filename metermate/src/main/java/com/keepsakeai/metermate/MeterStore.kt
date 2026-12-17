package com.keepsakeai.metermate

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Readings and the bill plan, on the phone only. */
class MeterStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("meter", Context.MODE_PRIVATE)

    fun readings(): List<Reading> = runCatching {
        val a = JSONArray(prefs.getString("readings", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Reading(o.getLong("id"), o.getLong("at"), o.getDouble("kwh"), o.optString("photo").ifBlank { null })
        }.sortedBy { it.atMillis }
    }.getOrDefault(emptyList())

    private fun saveReadings(list: List<Reading>) {
        val a = JSONArray()
        // A year of readings is plenty for the chart and the sums.
        list.sortedBy { it.atMillis }.takeLast(400).forEach {
            a.put(JSONObject().put("id", it.id).put("at", it.atMillis).put("kwh", it.kwh).put("photo", it.photo ?: ""))
        }
        prefs.edit().putString("readings", a.toString()).apply()
    }

    fun add(r: Reading) = saveReadings(readings().filterNot { it.id == r.id } + r)
    fun remove(id: Long) = saveReadings(readings().filterNot { it.id == id })

    var plan: Plan
        get() = Plan(
            startReading = prefs.getFloat("startReading", 0f).toDouble(),
            startMillis = prefs.getLong("startMillis", 0L),
            cycleDays = prefs.getInt("cycleDays", 30),
            ratePerUnit = prefs.getFloat("rate", 0f).toDouble(),
            fixedPerMonth = prefs.getFloat("fixed", 0f).toDouble(),
            otherPerMonth = prefs.getFloat("other", 0f).toDouble(),
            freeUnits = prefs.getInt("free", 0),
        )
        set(p) {
            prefs.edit()
                .putFloat("startReading", p.startReading.toFloat()).putLong("startMillis", p.startMillis)
                .putInt("cycleDays", p.cycleDays).putFloat("rate", p.ratePerUnit.toFloat())
                .putFloat("fixed", p.fixedPerMonth.toFloat()).putFloat("other", p.otherPerMonth.toFloat())
                .putInt("free", p.freeUnits).apply()
        }

    /** Starts a new cycle from a bill: its reading becomes the baseline. Older readings stay for the chart. */
    fun newCycle(reading: Double, atMillis: Long) {
        plan = plan.copy(startReading = reading, startMillis = atMillis)
        add(Reading(atMillis, atMillis, reading))
    }

    /** One-time flags, e.g. "warned:<cycle>:<outlook>". */
    fun firstTime(key: String): Boolean {
        if (prefs.getBoolean("once:$key", false)) return false
        prefs.edit().putBoolean("once:$key", true).apply()
        return true
    }
}
