package com.keepsakeai.app

import com.keepsakeai.app.phone.ImageSignals
import com.keepsakeai.app.phone.PhoneAlbums
import com.keepsakeai.app.phone.PhoneCare
import com.keepsakeai.app.phone.PhoneFile
import com.keepsakeai.app.phone.PhoneKinds
import com.keepsakeai.app.phone.PhoneSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class PhoneFilesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0, s: Int = 0) =
        LocalDateTime.of(y, m, d, h, min, s).atZone(zone).toInstant().toEpochMilli()
    private val now = at(2026, 12, 7, 18)

    private val blr = 12.97 to 77.59
    private val kodai = 10.24 to 77.49

    private fun file(
        name: String, takenAt: Long, kind: String = "photo", folder: String = "DCIM/Camera", place: String? = null,
        text: String? = null, ll: Pair<Double, Double>? = null, size: Long = 2_000_000, hash: Long? = null, sharp: Float? = null,
        source: String = "media", modified: Long = takenAt,
    ) = PhoneFile(
        uri = "content://media/$name", kind = kind, name = name, folder = folder, mime = if (kind == "doc") "application/pdf" else "image/jpeg",
        size = size, takenAt = takenAt, modifiedAt = modified, source = source, lat = ll?.first, lng = ll?.second, place = place, text = text,
        hash = hash, sharpness = sharp,
    )

    // ── Search ──

    @Test fun placeAndScreenshotFilter() {
        val files = listOf(
            file("Screenshot_1.png", at(2026, 11, 20), folder = "Pictures/Screenshots", place = "Kodaikanal"),
            file("IMG_1.jpg", at(2026, 11, 20), place = "Kodaikanal"),
            file("Screenshot_2.png", at(2026, 11, 2), folder = "Pictures/Screenshots", place = "Jayanagar, Bengaluru"),
        )
        val hits = PhoneSearch.search("screenshots from Kodaikanal", files, now, zone)
        assertEquals(listOf("Screenshot_1.png"), hits.map { it.file.name })
    }

    @Test fun wordsInsideFilesAndPrefixes() {
        val files = listOf(
            file("scan.pdf", at(2026, 3, 1), kind = "doc", folder = "Download", text = "Motor Insurance Policy Schedule KA01AB1234"),
            file("scarf.jpg", at(2026, 3, 1)),
        )
        assertEquals(listOf("scan.pdf"), PhoneSearch.search("insurance pdf", files, now, zone).map { it.file.name })
        assertEquals(listOf("scan.pdf"), PhoneSearch.search("insur", files, now, zone).map { it.file.name })
        assertTrue(PhoneSearch.search("car", files, now, zone).isEmpty())
    }

    @Test fun monthAndKindFiltersAlone() {
        val files = listOf(
            file("a.mp4", at(2025, 12, 10), kind = "video"),
            file("b.jpg", at(2025, 12, 11)),
            file("c.mp4", at(2026, 1, 3), kind = "video"),
            file("d.mp4", at(2026, 12, 3), kind = "video"),
        )
        // A month with no year means the latest one that has begun.
        assertEquals(listOf("d.mp4"), PhoneSearch.search("videos december", files, now, zone).map { it.file.name })
        assertEquals(listOf("a.mp4"), PhoneSearch.search("videos dec 2025", files, now, zone).map { it.file.name })
        assertEquals(listOf("d.mp4", "c.mp4", "a.mp4"), PhoneSearch.search("videos", files, now, zone).map { it.file.name })
    }

    @Test fun lastDiwaliUsesTheFestivalDates() {
        val p = PhoneSearch.parse("videos last diwali", now, zone)
        assertTrue(p.words.isEmpty())
        assertTrue(at(2026, 11, 7, 20) in p.range!!)
        assertFalse(at(2026, 10, 1) in p.range!!)
    }

    @Test fun emptyQueryFindsNothing() {
        assertTrue(PhoneSearch.search("  ", listOf(file("a.jpg", now)), now, zone).isEmpty())
    }

    // ── Albums ──

    @Test fun tripAwayFromHomeBecomesAnAlbumNamedAfterThePlace() {
        val home = (1..20).map { file("h$it.jpg", at(2026, 10, it), ll = blr, place = "Jayanagar, Bengaluru") }
        val trip = (0 until 12).map { i -> file("k$i.jpg", at(2026, 11, 20 + i / 5, 9 + i), ll = kodai, place = "Kodaikanal") }
        val albums = PhoneAlbums.build(home + trip, emptyList(), zone)
        val t = albums.single { it.type == PhoneAlbums.Type.TRIP }
        assertEquals("Kodaikanal", t.title)
        assertEquals(12, t.files.size)
    }

    @Test fun troveTripNameWins() {
        val home = (1..20).map { file("h$it.jpg", at(2026, 10, it), ll = blr) }
        val trip = (0 until 6).map { i -> file("k$i.jpg", at(2026, 12, 15, 9 + i), ll = kodai, place = "Kodaikanal") }
        val albums = PhoneAlbums.build(home + trip, listOf(PhoneAlbums.KnownTrip("Kodai with family", LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 17))), zone)
        assertEquals(listOf("Kodai with family"), albums.filter { it.type == PhoneAlbums.Type.TRIP }.map { it.title })
    }

    @Test fun busyEveningIsAnEvent() {
        val evening = (0 until 14).map { i -> file("e$i.jpg", at(2026, 11, 8, 19) + i * 300_000L, ll = blr, place = "Jayanagar, Bengaluru") }
        val albums = PhoneAlbums.build(evening, emptyList(), zone)
        val e = albums.single { it.type == PhoneAlbums.Type.EVENT }
        assertEquals("Diwali", e.title) // 8 Nov 2026 falls in the Diwali dates
    }

    @Test fun screenshotsSortedByWhatTheyShow() {
        assertEquals("tickets", PhoneAlbums.screenshotTopic(file("Screenshot_a.png", now, folder = "Pictures/Screenshots", text = "PNR 4521367890 Coach B2")))
        assertEquals("bills", PhoneAlbums.screenshotTopic(file("Screenshot_b.png", now, folder = "Pictures/Screenshots", text = "Payment successful UPI Ref 1234")))
        assertNull(PhoneAlbums.screenshotTopic(file("Screenshot_c.png", now, folder = "Pictures/Screenshots", text = "sunset")))
    }

    @Test fun runsAllowAOneDayGap() {
        val d = LocalDate.of(2026, 1, 1)
        assertEquals(2, PhoneAlbums.runs(listOf(d, d.plusDays(2), d.plusDays(10))).size)
    }

    // ── Care ──

    @Test fun ticketOnlyInWhatsAppIsAtRisk() {
        val wa = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"
        val r = PhoneCare.atRisk(listOf(
            file("IMG-1.jpg", now, folder = wa, text = "IRCTC E-Ticket PNR 123"),
            file("IMG-2.jpg", now, folder = wa, text = "Good morning"),
            file("IMG-3.jpg", now, text = "PNR 999"),
        ))
        assertEquals(listOf("ticket"), r.map { it.what })
    }

    @Test fun tidyFindsCopiesBurstsBlurAndForwards() {
        val wa = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"
        val t0 = at(2026, 11, 1, 10)
        val files = listOf(
            file("orig.jpg", t0 - 86_400_000, hash = 0x0F0F0F0FL, sharp = 300f, size = 1234),
            file("copy.jpg", t0, folder = "Pictures/Saved", hash = 0x0F0F0F0FL, sharp = 300f, size = 1234),
            file("b1.jpg", t0 + 10_000_000, hash = 0x00FF00FFL, sharp = 200f, size = 2_100_000),
            file("b2.jpg", t0 + 10_030_000, hash = 0x00FF00FEL, sharp = 400f, size = 2_200_000),
            file("blur.jpg", t0 + 50_000_000, hash = 0x123456789L, sharp = 10f, size = 2_300_000),
            file("gm.jpg", t0, folder = wa, text = "Good Morning! Have a blessed day", hash = 0x7777L, size = 2_400_000),
        )
        val g = PhoneCare.tidy(files, now).associate { it.kind to it.clear.map { f -> f.name } }
        assertEquals(listOf("copy.jpg"), g[PhoneCare.TidyKind.COPIES])
        assertEquals(listOf("b1.jpg"), g[PhoneCare.TidyKind.BURSTS])
        assertEquals(listOf("blur.jpg"), g[PhoneCare.TidyKind.BLURRY])
        assertEquals(listOf("gm.jpg"), g[PhoneCare.TidyKind.FORWARDS])
    }

    @Test fun bigOldDownloadsButNotRecentOnes() {
        val big = 40L * 1024 * 1024
        val files = listOf(
            file("old.zip", at(2026, 1, 1), kind = "doc", folder = "Download", size = big, source = "folder"),
            file("new.zip", at(2026, 12, 1), kind = "doc", folder = "Download", size = big, source = "folder"),
        )
        val g = PhoneCare.tidy(files, now).single()
        assertEquals(PhoneCare.TidyKind.OLD_DOWNLOADS, g.kind)
        assertEquals(listOf("old.zip"), g.clear.map { it.name })
        assertFalse(PhoneCare.canBin(g.clear.single()))
    }

    // ── Signals and kinds ──

    @Test fun dHashAndDistance() {
        val ramp = IntArray(72) { i -> 255 - (i % 9) * 20 } // brighter on the left: every bit set
        assertEquals(-1L, ImageSignals.dHash(ramp))
        assertEquals(64, ImageSignals.distance(0L, -1L))
    }

    @Test fun sharpEdgesScoreHigherThanFlat() {
        val w = 20; val h = 20
        val flat = IntArray(w * h) { 128 }
        val checker = IntArray(w * h) { i -> if ((i % w + i / w) % 2 == 0) 0 else 255 }
        assertEquals(0f, ImageSignals.sharpness(flat, w, h), 0.001f)
        assertTrue(ImageSignals.sharpness(checker, w, h) > 1000f)
    }

    @Test fun kindsAndFolders() {
        assertEquals("doc", PhoneKinds.kindOf("application/pdf", "a.pdf"))
        assertEquals("photo", PhoneKinds.kindOf("", "x.HEIC"))
        assertTrue(PhoneKinds.isScreenshot(file("Screenshot_2026.png", now, folder = "DCIM/Screenshots")))
        assertTrue(PhoneKinds.fromChatApp(file("a.jpg", now, folder = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images")))
        assertFalse(PhoneKinds.fromCamera(file("a.jpg", now, folder = "Pictures/Screenshots")))
    }
}
