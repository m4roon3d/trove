package com.keepsakeai.app.agent

import java.time.LocalTime

/** "Where should we eat tonight?": the job Pilot runs, and when the home card offers it. */
object EatTonight {
    /** Offered on home from 5 pm to 10 pm. */
    fun inWindow(t: LocalTime) = t.hour in 17..21

    fun prompt(with: List<String>, now: LocalTime): String = buildString {
        append("Where should the user eat tonight? It's ${now.hour}:${"%02d".format(now.minute)}. ")
        if (with.isNotEmpty()) append("They're going with ${with.joinToString(", ")}; read person() for each to see what they like. ")
        else append("Check upcoming for tonight's plans and who they're with. ")
        append(
            "Read open_list for their food & drink taste (loved places, cuisines, places they want to try, places marked not again) " +
                "and the weather for tonight. Use maps_search with near_me true, naming the user's area from their location, for places " +
                "within about 5 km that are open tonight and fit: give exactly 3 picks, " +
                "one they already love, one from their want-to-try list if any is open, and one new place that fits their taste. " +
                "Avoid anything marked not again. If rain is likely, prefer places that are easy to reach. For each: name, area, why it " +
                "fits, rough price for two, rating, and closing time. Keep the \"Places from Google Maps\" line. Answer in the reply; " +
                "don't save a card or add reminders."
        )
    }
}
