package com.keepsakeai.app

import com.keepsakeai.app.capture.PlaceMedia
import com.keepsakeai.app.ui.components.shareNoteOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceMediaTest {
    private val page = """
        <html><head>
          <meta property="og:image" content="https://cdn.stay.in/photos/villa-main.jpg?w=1200">
          <meta property="og:image" content="https://cdn.stay.in/photos/villa-main.jpg?w=600">
          <link rel="icon" href="/favicon.png">
          <script type="application/ld+json">
            {"@context":"https://schema.org","@type":"LodgingBusiness","name":"Misty Hills Homestay",
             "image":["https://cdn.stay.in/photos/room1.jpg",{"@type":"ImageObject","url":"https://cdn.stay.in/photos/view.webp"}],
             "subjectOf":{"@type":"VideoObject","name":"Walkthrough","contentUrl":"https://www.youtube.com/watch?v=abcDEF12345"}}
          </script>
        </head><body>
          <img src="/static/logo.png" width="120">
          <img data-src="https://cdn.stay.in/photos/pool.jpeg" width="800">
          <img src="https://cdn.stay.in/icons/wifi.svg">
          <iframe src="https://www.youtube.com/embed/ZYXwvu98765" title="Drone tour"></iframe>
          <a href="https://youtu.be/abcDEF12345">same video again</a>
        </body></html>
    """.trimIndent()

    @Test fun readsGalleryAndVideos() {
        val f = PlaceMedia.parse(page, "https://www.stay.in/villa/42")
        assertEquals(
            listOf(
                "https://cdn.stay.in/photos/villa-main.jpg?w=1200", "https://cdn.stay.in/photos/room1.jpg",
                "https://cdn.stay.in/photos/view.webp", "https://cdn.stay.in/photos/pool.jpeg",
            ), f.images
        )
        assertEquals(2, f.videos.size)
        assertEquals("https://www.youtube.com/watch?v=abcDEF12345", f.videos[0].url)
        assertEquals("https://i.ytimg.com/vi/abcDEF12345/hqdefault.jpg", f.videos[0].thumb)
        assertEquals("Walkthrough", f.videos[0].title)
        assertEquals("Drone tour", f.videos[1].title)
    }

    @Test fun placeLinksAndNotes() {
        assertTrue(PlaceMedia.looksLikePlace("https://www.airbnb.co.in/rooms/123", ""))
        assertTrue(PlaceMedia.looksLikePlace("https://example.com/x", "2 BHK flat for rent in Jayanagar"))
        assertTrue(PlaceMedia.looksLikePlace("https://maps.app.goo.gl/abc", ""))
        assertFalse(PlaceMedia.looksLikePlace("https://medium.com/some-article", "Why Kotlin coroutines"))
        assertTrue(PlaceMedia.noteAsksForMedia("get me some pics of this place"))
        assertFalse(PlaceMedia.noteAsksForMedia("for our anniversary"))
    }

    @Test fun youtubeResults() {
        val html = """..."videoRenderer":{"videoId":"Qw3rTy12345","thumbnail":{},"title":{"runs":[{"text":"Yercaud homestay tour & review"}]}..."videoRenderer":{"videoId":"Qw3rTy12345","title":{"runs":[{"text":"dup"}]}}"""
        val v = PlaceMedia.parseYoutubeResults(html)
        assertEquals(1, v.size)
        assertEquals("Yercaud homestay tour & review", v[0].title)
        assertEquals("PxQ1aB2cD3e", PlaceMedia.youtubeId("https://youtube.com/shorts/PxQ1aB2cD3e?si=x"))
    }

    @Test fun noteOnTheCard() {
        assertEquals("shortlist for Yercaud", shareNoteOf("https://airbnb.com/rooms/1\n\nMy note: shortlist for Yercaud\n\nArticle: Cottage"))
        assertNull(shareNoteOf("just a link"))
    }
}
