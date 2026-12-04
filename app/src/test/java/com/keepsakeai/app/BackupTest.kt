package com.keepsakeai.app

import com.keepsakeai.app.backup.BackupManager
import com.keepsakeai.app.data.local.IntentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    @Test fun keysAndPhoneOnlyFilesNeverGoInTheBackup() {
        assertTrue(BackupManager.skipPrefs("keepsake_ai_secure_prefs"))
        assertTrue(BackupManager.skipPrefs("__androidx_security_crypto_encrypted_prefs__"))
        assertTrue(BackupManager.skipPrefs("crash_reporter"))
        listOf("trips", "owed", "todos", "place_tasks", "together", "theme_prefs", "new_for_you", "money_prefs", "email_prefs")
            .forEach { assertFalse(it, BackupManager.skipPrefs(it)) }
    }

    @Test fun intentsRoundTrip() {
        val full = IntentEntity(id = 7, dedupeKey = "watch|3|dune", kind = "watch", subject = "Dune", memoryId = 3, person = "Arun",
            place = "PVR", lat = 12.9, lng = 77.6, dueAt = 1765000000000, amount = 450.0, status = "snoozed", snoozeUntil = 1766000000000,
            source = "ai", paramsJson = "{\"x\":1}", suggestion = "Saw a PVR payment", evidence = "Paid PVR", createdAt = 1, updatedAt = 2,
            closedAt = 3, lastNudgedAt = 4)
        assertEquals(full, BackupManager.intentFromJson(BackupManager.intentToJson(full)))
        val bare = IntentEntity(id = 8, dedupeKey = "todo||x", kind = "todo", subject = "x", createdAt = 1, updatedAt = 1)
        assertEquals(bare, BackupManager.intentFromJson(BackupManager.intentToJson(bare)))
    }
}
