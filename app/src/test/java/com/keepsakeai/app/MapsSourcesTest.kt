package com.keepsakeai.app

import com.keepsakeai.app.ai.MapsSources
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsSourcesTest {
    private fun cand(json: String) = JSONObject(json)

    @Test fun mapsChunksBecomeLinksAndWebOnesAreSkipped() {
        val c = cand("""{"groundingMetadata":{"groundingChunks":[
            {"maps":{"uri":"https://maps.google.com/?cid=1","title":"Third Wave Coffee"}},
            {"web":{"uri":"https://x.com","title":"x"}},
            {"maps":{"uri":"https://maps.google.com/?cid=2","title":"Brahmin's [Coffee] Bar"}},
            {"maps":{"uri":"https://maps.google.com/?cid=1","title":"Third Wave Coffee"}}]}}""")
        val places = MapsSources.places(c)
        assertEquals(listOf("Third Wave Coffee", "Brahmin's [Coffee] Bar"), places.map { it.title })
        val line = MapsSources.line(places)
        assertTrue(line.contains("[Third Wave Coffee](https://maps.google.com/?cid=1)"))
        assertTrue(line.contains("[Brahmin's (Coffee) Bar](https://maps.google.com/?cid=2)"))
        assertTrue(line.endsWith("*Places from Google Maps*"))
    }

    @Test fun nothingWithoutMaps() {
        assertEquals("", MapsSources.line(MapsSources.places(cand("""{"content":{}}"""))))
    }
}
