package com.keepsakeai.app

import com.keepsakeai.app.share.ShareText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTextTest {
    @Test fun cleansMarkdownAndMarkers() {
        assertEquals("Lunch at Jollygunj", ShareText.clean("**Lunch** at [[place: Jollygunj | Indiranagar]]"))
        assertEquals("Book here", ShareText.clean("[Book here](https://booking.com/x) https://x.y/z"))
    }

    @Test fun linesKeepShape() {
        val l = ShareText.lines("## Day 1\n- Breakfast at **Mavalli**\n\n\n1. Lalbagh walk\n\n*Places from Google Maps*\n")
        assertEquals(listOf("Day 1", "Breakfast at Mavalli", "", "Lalbagh walk"), l.map { it.text })
        assertTrue(l[0].heading && l[1].bullet && l[3].bullet)
    }

    @Test fun longOnesAreCut() {
        val l = ShareText.lines((1..40).joinToString("\n") { "line $it" }, max = 10)
        assertEquals(10, l.size)
        assertEquals("…", l.last().text)
    }
}
