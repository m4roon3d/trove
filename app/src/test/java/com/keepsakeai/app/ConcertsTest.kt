package com.keepsakeai.app

import com.keepsakeai.app.agent.Concerts
import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.songs.SongFind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ConcertsTest {
    private val today = LocalDate.of(2026, 12, 18)
    private var id = 1L
    private fun song(title: String, artist: String) = MemoryEntity(id = id++, title = "$title — $artist", aiSummary = "By $artist from an album (2010). Found by humming.", rawContent = "$title — $artist",
        collectionName = SongFind.COLLECTION, source = CaptureSource.TEXT_NOTE, tagsCsv = SongFind.TAG, createdAt = id)

    @Test fun artistsFromSavedSongs() {
        val songs = listOf(
            song("Munbe Vaa", "A. R. Rahman"), song("Kun Faya Kun", "A. R. Rahman, Javed Ali"),
            song("Tum Hi Ho", "Arijit Singh"),
        )
        assertEquals(listOf("A. R. Rahman", "Arijit Singh", "Javed Ali"), Concerts.artists(songs))
    }

    private val answer = """```json {"gigs":[
      {"artist":"Prateek Kuhad","title":"Silhouettes Tour","venue":"Phoenix Marketcity","city":"Bengaluru","date":"2027-02-14","price":"₹1,499 onwards","url":"https://www.district.in/x","fit":"similar","why":"indie, like your saves"},
      {"artist":"A. R. Rahman","title":"Wonderment Tour","venue":"Embassy Riding School","city":"Bengaluru","date":"2027-03-07","price":null,"url":"https://in.bookmyshow.com/y","fit":"yours","why":"you save a lot of his songs"},
      {"artist":"Coldplay","title":"Music of the Spheres","venue":"Kanteerava","city":"Bengaluru","date":"2027-01-20","price":"₹4,500","url":null,"fit":"big","why":""},
      {"artist":"Too Late","title":"x","venue":"y","city":"z","date":"2027-06-01","fit":"big"},
      {"artist":"Past","title":"x","venue":"y","city":"z","date":"2026-12-01","fit":"big"}
    ]}```"""

    @Test fun parsesThreeMonthsAndRanksYoursFirst() {
        val gigs = Concerts.parse(answer, today)
        assertEquals(3, gigs.size)                   // outside the 3 months and in the past are dropped
        val ranked = Concerts.rank(gigs, listOf("A. R. Rahman", "Arijit Singh"))
        assertEquals(listOf("A. R. Rahman", "Prateek Kuhad", "Coldplay"), ranked.map { it.artist })
        val a = Concerts.action(ranked[0], listOf("A. R. Rahman"))
        assertTrue(a.title.startsWith("🎤 A. R. Rahman live · Sun 7 Mar, Embassy Riding School"))
        assertEquals("concert_interested", a.tool)
        assertTrue(Concerts.action(ranked[2], emptyList()).title.startsWith("🎶 Music of the Spheres"))
        assertEquals(emptyList<Any>(), Concerts.parse("nothing", today))
    }

    @Test fun internationalShowsGetTheirShare() {
        fun g(a: String, fit: String, d: Int) = Concerts.Gig(a, a, "Venue", "City", today.plusDays(d.toLong()), null, null, fit, "")
        val gigs = (1..8).map { g("Similar $it", "similar", it) } + listOf(g("Coldplay", "international", 40), g("Dua Lipa", "international", 50)) +
            listOf(g("A. R. Rahman", "yours", 60))
        val picked = Concerts.pick(Concerts.rank(gigs, listOf("A. R. Rahman")), n = 6, intl = 4)
        assertEquals(6, picked.size)
        assertEquals("A. R. Rahman", picked.first().artist)
        assertTrue(picked.any { it.artist == "Coldplay" } && picked.any { it.artist == "Dua Lipa" })
        assertTrue(Concerts.action(picked.first { it.artist == "Dua Lipa" }, emptyList()).title.startsWith("🎸 Dua Lipa live"))
        assertTrue(Concerts.internationalPrompt("Pune", today, emptyList()).contains("in or near\nPune") ||
            Concerts.internationalPrompt("Pune", today, emptyList()).contains("Pune, India"))
    }
}
