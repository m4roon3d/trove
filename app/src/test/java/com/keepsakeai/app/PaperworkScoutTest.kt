package com.keepsakeai.app

import com.keepsakeai.app.data.preferences.KeepReminder
import com.keepsakeai.app.phone.PaperworkScout
import com.keepsakeai.app.phone.PhoneFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PaperworkScoutTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 9, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(2026, 12, 20)
    private fun doc(name: String, text: String) = PhoneFile("content://x/$name", "doc", name, "Download", "application/pdf", 1000, now, now, "folder", text = text)

    @Test fun namesDocumentsWell() {
        assertEquals("Car insurance · KA03MX1234", PaperworkScout.title("Insurance", "Private car package policy. Vehicle KA 03 MX 1234", "policy.pdf"))
        assertEquals("Health insurance · Star Health", PaperworkScout.title("Insurance", "Star Health family health floater", "IMG_2041.jpg"))
        assertEquals("Warranty · Sony", PaperworkScout.title("Warranty", "Sony India warranty card", "scan 12.pdf"))
        assertEquals("Passport", PaperworkScout.title("Passport", "Republic of India passport", "IMG_20250101.jpg"))
    }

    @Test fun findsNewOnesAndSkipsKnownOnes() {
        val files = listOf(
            doc("car.pdf", "Motor insurance policy. Vehicle KA 03 MX 1234. Policy valid till 14 Mar 2027."),
            doc("tv.pdf", "Sony warranty valid till 10 Jan 2027."),
            doc("old.pdf", "Warranty valid till 1 Jan 2020"),
        )
        val known = listOf(KeepReminder(1, "Warranty · Sony ends", at(2027, 1, 10), "expiry", 0, hasTime = false))
        val f = PaperworkScout.finds(files, known, now)
        assertEquals(1, f.size)
        assertTrue(f.single().title.startsWith("Car insurance"))
    }
}
