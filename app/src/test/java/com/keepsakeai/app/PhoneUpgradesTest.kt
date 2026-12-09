package com.keepsakeai.app

import com.keepsakeai.app.phone.PhoneAlbums
import com.keepsakeai.app.phone.PhoneCare
import com.keepsakeai.app.phone.PhoneFile
import com.keepsakeai.app.phone.PhoneSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class PhoneUpgradesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(2026, 12, 9, 9)

    private fun f(name: String, takenAt: Long = now, kind: String = "photo", folder: String = "DCIM/Camera", labels: String? = null,
                  text: String? = null, size: Long = 1_000_000, source: String = "media", sharp: Float? = null, place: String? = null) =
        PhoneFile("content://x/$name", kind, name, folder, "", size, takenAt, takenAt, source, labels = labels, text = text, sharpness = sharp, place = place)

    @Test fun searchFindsWhatsInThePicture() {
        val files = listOf(f("IMG_1.jpg", labels = "dog, grass, pet"), f("IMG_2.jpg", labels = "food, plate"), f("IMG_3.jpg", labels = "beach, sky"))
        assertEquals(listOf("IMG_1.jpg"), PhoneSearch.search("dogs", files, now, zone).map { it.file.name })
        assertEquals(listOf("IMG_2.jpg"), PhoneSearch.search("photos of food", files, now, zone).map { it.file.name })
    }

    @Test fun oldInstallersKeepTheNewest() {
        val files = listOf(
            f("app-debug.apk", at(2026, 12, 8), "doc", "Download", source = "allfiles", size = 70_000_000),
            f("app-debug (1).apk", at(2026, 12, 9), "doc", "Download", source = "allfiles", size = 70_000_000),
            f("app-debug (2).apk", at(2026, 12, 7), "doc", "Download", source = "allfiles", size = 70_000_000),
            f("whatsapp.apk", at(2026, 1, 2), "doc", "Download", source = "allfiles"),
        )
        val g = PhoneCare.tidy(files, now).single { it.kind == PhoneCare.TidyKind.OLD_APKS }
        assertEquals(listOf("app-debug (1).apk"), g.keep.map { it.name })
        assertEquals(setOf("app-debug.apk", "app-debug (2).apk", "whatsapp.apk"), g.clear.map { it.name }.toSet())
        assertTrue(g.clear.all { PhoneCare.canDelete(it) })
        assertEquals("app-debug", PhoneCare.apkBase("App-Debug (12).apk"))
        assertEquals("trove", PhoneCare.apkBase("trove-v2.4.1.apk"))
    }

    @Test fun storageSlicesBiggestFirst() {
        val s = PhoneCare.storage(listOf(
            f("v.mp4", kind = "video", size = 900), f("a.jpg", size = 100), f("w.jpg", folder = "WhatsApp/Media", size = 300),
        ))
        assertEquals(listOf("Videos", "WhatsApp & chats", "Photos"), s.map { it.label })
    }

    @Test fun documentEndDates() {
        val e = PhoneCare.expiring(listOf(
            f("policy.pdf", kind = "doc", folder = "Download", text = "Motor Insurance Policy. Policy valid till 14 Mar 2027."),
            f("old.pdf", kind = "doc", folder = "Download", text = "Warranty valid till 1 Jan 2020"),
        ), now, java.util.TimeZone.getTimeZone("Asia/Kolkata"))
        assertEquals(listOf("Insurance"), e.map { it.what })
        assertEquals(LocalDate.of(2027, 3, 14), java.time.Instant.ofEpochMilli(e.single().endsAt).atZone(zone).toLocalDate())
    }

    @Test fun onThisDayAndHighlights() {
        val files = listOf(f("a.jpg", at(2025, 12, 9)), f("b.jpg", at(2024, 12, 9)), f("c.jpg", at(2025, 12, 10)), f("s.png", at(2025, 12, 9), folder = "Pictures/Screenshots"))
        val otd = PhoneAlbums.onThisDay(files, LocalDate.of(2026, 12, 9), zone)
        assertEquals(listOf(2025, 2024), otd.map { it.first })
        assertEquals(listOf("a.jpg"), otd.first().second.map { it.name })

        val trip = (0 until 20).map { i -> f("t$i.jpg", at(2026, 11, 20, 8) + i * 600_000L, place = if (i < 10) "Kodaikanal" else "Coaker's Walk", sharp = i.toFloat()) }
        val best = PhoneAlbums.highlights(trip, 2)
        assertEquals(listOf("t9.jpg", "t19.jpg"), best.map { it.name })
    }
}
