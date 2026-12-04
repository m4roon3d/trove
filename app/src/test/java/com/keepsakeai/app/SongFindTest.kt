package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.songs.Song
import com.keepsakeai.app.songs.SongFind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongFindTest {
    @Test fun readsAListWithFencesAndProse() {
        val raw = """Here you go:
            ```json
            [{"title": "Kannalane", "artist": "K. S. Chithra; A. R. Rahman", "album": "Bombay", "year": "1995", "language": "Tamil", "why": "Wedding song, rain"},
             {"title": "Kannalane", "artist": "K. S. Chithra; A. R. Rahman", "album": "Bombay", "year": "1995"},
             {"title": "", "artist": "nobody"},
             {"title": "Tum Hi Ho", "artist": "Arijit Singh", "album": "Aashiqui 2", "year": "2013-04-05", "language": "null"}]
            ```"""
        val s = SongFind.parse(raw)
        assertEquals(listOf("Kannalane", "Tum Hi Ho"), s.map { it.title }) // duplicate and blank dropped
        assertEquals("2013", s[1].year)
        assertEquals("", s[1].language)
        assertEquals("Kannalane — K. S. Chithra; A. R. Rahman", s[0].label)
    }

    @Test fun readsTheAudioAnswer() {
        val raw = """{"heard": "female voice, Tamil, slow, words like 'kannalane'", "matches": [{"title": "Kannalane", "artist": "K. S. Chithra"}]}"""
        assertEquals(listOf("Kannalane"), SongFind.parse(raw).map { it.title })
        assertEquals("female voice, Tamil, slow, words like 'kannalane'", SongFind.heard(raw))
        assertTrue(SongFind.parse("""{"heard": "a drum loop", "matches": []}""").isEmpty())
        assertTrue(SongFind.parse("Sorry, I can't tell.").isEmpty())
    }

    @Test fun linksSearchTheMusicApps() {
        val l = SongFind.links(Song("Tum Hi Ho", "Arijit Singh, Mithoon")).toMap()
        assertEquals("https://open.spotify.com/search/Tum%20Hi%20Ho%20Arijit%20Singh", l["Spotify"])
        assertEquals("https://music.youtube.com/search?q=Tum+Hi+Ho+Arijit+Singh", l["YouTube Music"])
        assertEquals("https://www.jiosaavn.com/search/Tum%20Hi%20Ho%20Arijit%20Singh", l["JioSaavn"])
        assertEquals("https://music.apple.com/in/search?term=Tum+Hi+Ho+Arijit+Singh", l["Apple Music"])
    }

    @Test fun findsYourOwnSongs() {
        fun m(id: Long, title: String, raw: String, tags: String, coll: String = "Music") =
            MemoryEntity(id = id, title = title, rawContent = raw, aiSummary = "", collectionName = coll, source = CaptureSource.TEXT_NOTE, tagsCsv = tags, createdAt = id)
        val list = listOf(
            m(1, "Kannalane — K. S. Chithra", "Found by listening, near Toit", "song,to listen"),
            m(2, "Song Arun sent", "Arun: you have to hear this", "to listen", coll = "Notes"),
            m(3, "Arun's birthday", "party at home", "people", coll = "Notes"),
        )
        assertEquals(listOf(2L, 1L), SongFind.own(list, "").map { it.id })
        assertEquals(listOf(2L), SongFind.own(list, "arun").map { it.id })
        assertEquals(listOf(1L), SongFind.own(list, "toit").map { it.id })
    }

    @Test fun cardKeepsNoLyrics() {
        val t = SongFind.cardText(Song("Tum Hi Ho", "Arijit Singh", "Aashiqui 2", "2013", "Hindi", "the one from the rain scene"), "by humming", "near Indiranagar, on 4 Dec 2026")
        assertTrue(t.startsWith("Tum Hi Ho — Arijit Singh\nAashiqui 2 · 2013 · Hindi\n\nFound by humming, near Indiranagar, on 4 Dec 2026"))
        assertTrue("[Spotify](https://open.spotify.com/search/" in t)
    }
}

class SongCardLinksTest {
    @Test fun splitsTheCardIntoTextAndButtons() {
        val raw = SongFind.cardText(Song("Pyaar Yeh Jaane Kaisa Hai", "Suresh Wadkar & Kavita Krishnamurthy", "Rangeela", "1995", "Hindi"),
            "by listening", "near J. P. Nagar, on 4 Dec 2026, 11:04 PM")
        assertEquals(listOf("Spotify", "YouTube Music", "JioSaavn", "Apple Music"), SongFind.linksIn(raw).map { it.first })
        val text = SongFind.withoutLinks(raw)
        assertEquals(false, "http" in text)
        assertTrue(text.endsWith("Found by listening, near J. P. Nagar, on 4 Dec 2026, 11:04 PM"))
        // Other links in a note stay in the text.
        assertEquals("See [Booking.com](https://booking.com/x)", SongFind.withoutLinks("See [Booking.com](https://booking.com/x)"))
    }
}
