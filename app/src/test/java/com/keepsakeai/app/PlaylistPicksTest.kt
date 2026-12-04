package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.songs.PlaylistPicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistPicksTest {
    private val answer = """```json
        [{"service": "Spotify", "name": "90s Bollywood Romance", "url": "https://open.spotify.com/playlist/37i9dQZF1DX0XUfTFmNBRM", "why": "Rangeela era", "new": false},
         {"service": "spotify", "name": "Kavita Krishnamurthy Hits", "url": "https://evil.example.com/playlist", "why": "", "new": true},
         {"service": "YT Music", "name": "Hindi Melodies", "url": null, "why": "", "new": false},
         {"service": "JioSaavn", "name": "Best of Suresh Wadkar", "url": "https://www.jiosaavn.com/featured/best-of-suresh-wadkar/abc", "new": true},
         {"service": "Apple Music", "name": "Bollywood 90s Essentials", "url": "https://music.apple.com/in/playlist/x/pl.123"},
         {"service": "Deezer", "name": "Not ours", "url": "https://deezer.com/x"},
         {"service": "Spotify", "name": "90s bollywood romance!", "url": "https://open.spotify.com/playlist/other"}]
        ```"""

    @Test fun keepsRealLinksAndSearchesForTheRest() {
        val p = PlaylistPicks.parse(answer, emptySet())
        assertEquals(5, p.size) // Deezer and the duplicate are dropped
        val byName = p.associateBy { it.name }
        assertEquals("https://open.spotify.com/playlist/37i9dQZF1DX0XUfTFmNBRM", byName["90s Bollywood Romance"]!!.url)
        // A link to some other site never goes through; it becomes a search on that service.
        assertEquals("https://open.spotify.com/search/Kavita%20Krishnamurthy%20Hits/playlists", byName["Kavita Krishnamurthy Hits"]!!.url)
        assertEquals("https://music.youtube.com/search?q=Hindi+Melodies", byName["Hindi Melodies"]!!.url)
        assertEquals("YouTube Music", byName["Hindi Melodies"]!!.service)
        assertTrue(byName["Best of Suresh Wadkar"]!!.isNew)
    }

    @Test fun spreadsAcrossServicesAndSkipsWhatWasShown() {
        val first = PlaylistPicks.parse(answer, emptySet(), max = 4)
        assertEquals(setOf("Spotify", "YouTube Music", "JioSaavn", "Apple Music"), first.map { it.service }.toSet())
        val seen = setOf("Spotify|90s bollywood romance", "JioSaavn|best of suresh wadkar")
        val next = PlaylistPicks.parse(answer, seen)
        assertTrue(next.none { it.name == "90s Bollywood Romance" || it.name == "Best of Suresh Wadkar" })
    }

    @Test fun tasteComesFromSavedSongs() {
        fun m(id: Long, title: String, raw: String, coll: String = "Music", tags: String = "song,to listen") =
            MemoryEntity(id = id, title = title, rawContent = raw, aiSummary = "", collectionName = coll, source = CaptureSource.TEXT_NOTE, tagsCsv = tags, createdAt = id)
        val list = listOf(
            m(1, "Pyaar Yeh Jaane Kaisa Hai — Suresh Wadkar & Kavita Krishnamurthy", "Pyaar Yeh Jaane Kaisa Hai — …\nRangeela · 1995 · Hindi\n\nFound by listening"),
            m(2, "Kannalane — K. S. Chithra", "Kannalane — K. S. Chithra\nBombay · 1995 · Tamil"),
            m(3, "Groceries", "milk", coll = "Notes", tags = "todo"),
        )
        assertEquals(listOf("Kannalane — K. S. Chithra (Bombay · 1995 · Tamil)",
            "Pyaar Yeh Jaane Kaisa Hai — Suresh Wadkar & Kavita Krishnamurthy (Rangeela · 1995 · Hindi)"), PlaylistPicks.tasteLines(list))
    }
}
