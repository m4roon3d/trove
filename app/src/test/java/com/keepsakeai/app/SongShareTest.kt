package com.keepsakeai.app

import com.keepsakeai.app.songs.Song
import com.keepsakeai.app.songs.SongShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongShareTest {
    @Test fun shazam() {
        val s = SongShare.detect("I used Shazam to discover Pyaar Yeh Jaane Kaisa Hai by Suresh Wadkar & Kavita Krishnamurthy. https://www.shazam.com/track/53182343/pyaar-yeh-jaane-kaisa-hai")!!
        assertEquals("Shazam", s.service)
        assertEquals("Pyaar Yeh Jaane Kaisa Hai", s.title)
        assertEquals("Suresh Wadkar & Kavita Krishnamurthy", s.artist)
        assertEquals("https://www.shazam.com/track/53182343/pyaar-yeh-jaane-kaisa-hai", s.url)
        assertEquals("tum hi ho", SongShare.detect("https://www.shazam.com/song/1440841545/tum-hi-ho")!!.title)
        assertNull(SongShare.detect("https://www.shazam.com/track/53182343")!!.title) // bare id: looked up by link
    }

    @Test fun otherServices() {
        val sp = SongShare.detect("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B?si=abc")!!
        assertEquals("Spotify", sp.service)
        assertNull(SongShare.detect("https://open.spotify.com/playlist/37i9dQZF1DX0XUfTFmNBRM")) // a playlist isn't a song
        assertEquals("YouTube Music", SongShare.detect("https://music.youtube.com/watch?v=abc123&si=x")!!.service)
        assertEquals("kannalane", SongShare.detect("https://www.jiosaavn.com/song/kannalane/ABcdEF")!!.title)
        val am = SongShare.detect("https://music.apple.com/in/album/rangeela/1440841545?i=1440841562")!!
        assertEquals("1440841562", am.trackId)
        assertEquals("tum hi ho", SongShare.detect("https://gaana.com/song/tum-hi-ho")!!.title)
        assertNull(SongShare.detect("Have a look https://www.youtube.com/watch?v=abc")) // plain YouTube could be anything
        assertNull(SongShare.detect("Dinner at Toit tonight?"))
    }

    @Test fun splitsTitleAndArtist() {
        assertEquals("Kannalane" to "A.R. Rahman", SongShare.split("Kannalane · A.R. Rahman"))
        assertEquals("Tum Hi Ho" to "Arijit Singh", SongShare.split("Tum Hi Ho by Arijit Singh"))
        assertEquals("Malare" to "", SongShare.split("Malare"))
    }

    @Test fun matchesGeminisAnswerToTheShare() {
        assertTrue(SongShare.sameSong(Song("Pyaar Yeh Jaane Kaisa Hai"), Song("Pyaar Ye Jaane Kaisa Hai")))
        assertTrue(SongShare.sameSong(Song("Tum Hi Ho"), Song("tum hi ho")))
        assertFalse(SongShare.sameSong(Song("Rangeela Re"), Song("Pyaar Yeh Jaane Kaisa Hai")))
    }
}

class GoogleShareTest {
    @Test fun readsTheSearch() {
        assertEquals("kannalane song lyrics", com.keepsakeai.app.capture.LinkContentExtractor.googleQuery("https://www.google.com/search?q=kannalane+song+lyrics&kgmid=/g/11b&hl=en-IN"))
        assertEquals("tum hi ho", com.keepsakeai.app.capture.LinkContentExtractor.googleQuery("https://www.google.co.in/search?client=ms-android&q=tum%20hi%20ho"))
        assertNull(com.keepsakeai.app.capture.LinkContentExtractor.googleQuery("https://www.google.com/maps/search/?api=1&query=toit"))
        assertTrue(com.keepsakeai.app.capture.LinkContentExtractor.isGoogleShortLink("https://share.google/R1Twvi5KvZQGconBT"))
        assertTrue(com.keepsakeai.app.capture.LinkContentExtractor.isGoogleShortLink("https://search.app/abc123"))
        assertFalse(com.keepsakeai.app.capture.LinkContentExtractor.isGoogleShortLink("https://maps.app.goo.gl/xyz"))
    }

    @Test fun songSearches() {
        assertEquals("kannalane", SongShare.songQuery("kannalane song lyrics"))
        assertEquals("pyaar yeh jaane kaisa hai rangeela", SongShare.songQuery("pyaar yeh jaane kaisa hai rangeela song"))
        assertNull(SongShare.songQuery("toit indiranagar timings"))
        assertTrue(SongShare.searchIsSong("pyaar yeh jaane kaisa hai", Song("Pyaar Yeh Jaane Kaisa Hai")))
        assertTrue(SongShare.searchIsSong("tum hi ho arijit singh", Song("Tum Hi Ho")))
        assertFalse(SongShare.searchIsSong("rangeela", Song("Rangeela Re"))) // a film search isn't a song search
        assertFalse(SongShare.searchIsSong("toit indiranagar", Song("Toit")))
    }
}

class AnyShareSongTest {
    @Test fun spotsMusicAndChecksTheSongIsNamed() {
        assertTrue(SongShare.aboutMusic("", "Pyaar Yeh Jaane Kaisa Hai", "A romantic Hindi film song from Rangeela", "music,bollywood"))
        assertFalse(SongShare.aboutMusic("Dinner at Toit", "Toit Brewpub", "A brewpub in Indiranagar", "food"))
        val s = Song("Pyaar Yeh Jaane Kaisa Hai", "Suresh Wadkar")
        assertTrue(SongShare.mentioned(s, "Google search: pyaar yeh jaane kaisa hai lyrics"))
        assertFalse(SongShare.mentioned(Song("Rangeela Re"), "Google search: rangeela movie songs"))
    }
}
