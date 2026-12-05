package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.songs.Song
import com.keepsakeai.app.songs.SongCovers
import com.keepsakeai.app.songs.SongFind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongCoversTest {
    private val itunes = """{"resultCount": 3, "results": [
        {"trackName": "Pyaar Ye Jaane Kaisa (Remix)", "artistName": "DJ Someone", "collectionName": "Club Mix 2019", "artworkUrl100": "https://is1-ssl.mzstatic.com/a/remix/100x100bb.jpg"},
        {"trackName": "Pyaar Yeh Jaane Kaisa Hai", "artistName": "Suresh Wadkar & Kavita Krishnamurthy", "collectionName": "Rangeela (Original Motion Picture Soundtrack)", "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/ab/cd/rangeela.jpg/100x100bb.jpg"},
        {"trackName": "Rangeela Re", "artistName": "Asha Bhosle", "collectionName": "Rangeela", "artworkUrl100": "https://is1-ssl.mzstatic.com/x/100x100bb.jpg"}]}"""

    @Test fun picksTheRightSongsArtInLargeSize() {
        val s = Song("Pyaar Yeh Jaane Kaisa Hai", "Suresh Wadkar & Kavita Krishnamurthy", "Rangeela", "1995", "Hindi")
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Music/v4/ab/cd/rangeela.jpg/600x600bb.jpg", SongCovers.pickItunes(itunes, s))
    }

    @Test fun noArtWhenNothingIsThisSong() {
        assertNull(SongCovers.pickItunes(itunes, Song("Kannalane", "K. S. Chithra", "Bombay")))
        assertNull(SongCovers.pickItunes("""{"resultCount": 0, "results": []}""", Song("Anything")))
    }

    @Test fun readsTheSongBackFromACard() {
        val raw = SongFind.cardText(Song("Pyaar Yeh Jaane Kaisa Hai", "Suresh Wadkar & Kavita Krishnamurthy", "Rangeela", "1995", "Hindi"), "by listening", "on 4 Dec 2026")
        val m = MemoryEntity(id = 1, title = "x", rawContent = raw, aiSummary = "", collectionName = "Music", source = CaptureSource.TEXT_NOTE, tagsCsv = "song,to listen,hindi")
        assertEquals(Song("Pyaar Yeh Jaane Kaisa Hai", "Suresh Wadkar & Kavita Krishnamurthy", "Rangeela", "1995", "Hindi"), SongCovers.songOf(m))
        assertNull(SongCovers.songOf(m.copy(collectionName = "Notes", tagsCsv = "")))
    }

    @Test fun drawnSleevesAreSteadyPerSong() {
        assertEquals(com.keepsakeai.app.ui.components.sleeveColours("Kannalane"), com.keepsakeai.app.ui.components.sleeveColours("kannalane"))
    }
}
