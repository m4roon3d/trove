package com.keepsakeai.app

import com.keepsakeai.app.songs.PlaylistPicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistClustersTest {
    private val answer = """[
      {"cluster":"90s Hindi film duets","service":"Spotify","name":"90s Bollywood Romance","url":null,"why":"a","new":false},
      {"cluster":"90s Hindi film duets","service":"JioSaavn","name":"Kumar Sanu Duets","url":null,"why":"b","new":false},
      {"cluster":"90s Hindi film duets","service":"Apple Music","name":"Alka Yagnik Essentials","url":null,"why":"c","new":false},
      {"cluster":"Tamil melodies","service":"YouTube Music","name":"Ilaiyaraaja Melodies","url":null,"why":"d","new":true},
      {"cluster":"Tamil melodies","service":"Spotify","name":"Tamil Soft Hits","url":null,"why":"e","new":false},
      {"cluster":"Indie chill","service":"Spotify","name":"Indie India","url":null,"why":"f","new":false}
    ]"""

    @Test fun twoPerClusterAtMostAndGroupedTogether() {
        val p = PlaylistPicks.parse(answer, emptySet())
        assertEquals(5, p.size)
        assertEquals(2, p.count { it.cluster == "90s Hindi film duets" })
        val g = PlaylistPicks.grouped(p)
        assertEquals(listOf("90s Hindi film duets", "Tamil melodies", "Indie chill"), g.map { it.first })
        assertEquals(setOf("Spotify", "JioSaavn"), g[0].second.map { it.service }.toSet())
    }

    @Test fun smallMaxStillSpansClusters() {
        val p = PlaylistPicks.parse(answer, emptySet(), max = 3)
        assertEquals(3, p.map { it.cluster }.distinct().size)
        assertTrue(p.any { it.isNew })
    }
}
