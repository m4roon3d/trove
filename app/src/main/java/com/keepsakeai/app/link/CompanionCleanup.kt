package com.keepsakeai.app.link

import android.content.Context
import com.keepsakeai.app.data.preferences.ReminderStore
import com.keepsakeai.core.TroveLinkContract

/**
 * Meter Mate no longer shares anything with trove. Once, take away the electricity cards it posted before, so
 * none linger on Home. Only cards a companion app made (their ids are set apart) and titled "Electricity:" go.
 */
object CompanionCleanup {
    fun run(context: Context) {
        val prefs = context.getSharedPreferences("companion_cleanup", Context.MODE_PRIVATE)
        if (prefs.getBoolean("metermate_cards_removed", false)) return
        val store = ReminderStore(context)
        store.all().filter { TroveLinkContract.isCompanionId(it.id) && it.title.startsWith("Electricity:") }
            .forEach { store.remove(it.id) }
        prefs.edit().putBoolean("metermate_cards_removed", true).apply()
    }
}
