package com.keepsakeai.app.ui.components

/** Counts of [times] per week for the last [weeks] weeks, oldest first. */
fun weeklyCounts(times: List<Long>, weeks: Int = 8, now: Long = System.currentTimeMillis()): List<Float> {
    val week = 7L * 24 * 60 * 60 * 1000
    val out = FloatArray(weeks)
    times.forEach { t -> val ago = ((now - t) / week).toInt(); if (t <= now && ago in 0 until weeks) out[weeks - 1 - ago] += 1f }
    return out.toList()
}

/** Counts of [times] per day for the last [days] days, oldest first. */
fun dailyCounts(times: List<Long>, days: Int = 14, now: Long = System.currentTimeMillis()): List<Float> {
    val today = com.keepsakeai.app.ui.spend.startOfDay(now)
    val day = 24L * 60 * 60 * 1000
    val out = FloatArray(days)
    times.forEach { t -> val ago = Math.floorDiv(today - com.keepsakeai.app.ui.spend.startOfDay(t), day).toInt(); if (ago in 0 until days) out[days - 1 - ago] += 1f }
    return out.toList()
}
