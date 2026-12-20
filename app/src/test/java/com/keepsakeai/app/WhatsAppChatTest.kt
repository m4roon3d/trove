package com.keepsakeai.app

import com.keepsakeai.app.chat.WhatsAppChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class WhatsAppChatTest {
    private val android = """
        12/11/26, 9:41 pm - Messages and calls are end-to-end encrypted.
        12/11/26, 9:41 pm - Ravi: hey
        12/11/26, 9:42 pm - Me: hi da
        12/11/26, 9:43 pm - Ravi: let's do Toit on Saturday at 8 pm?
        12/11/26, 9:44 pm - Me: done, booking a table
        12/11/26, 9:45 pm - Ravi: <Media omitted>
        13/11/26, 10:02 am - Ravi: address is 298 100 Feet Rd, Indiranagar 560038
        continued line here
        14/11/26, 8:00 am - Me: ok
        14/11/26, 8:01 am - Ravi: 👍
        14/11/26, 8:02 am - Ravi: random chat
    """.trimIndent()

    @Test fun readsAndroidExports() {
        assertTrue(WhatsAppChat.looksLike(android))
        val m = WhatsAppChat.parse(android)
        assertEquals("Ravi", m.first().sender)
        assertEquals(LocalDateTime.of(2026, 11, 12, 21, 43), m[2].at)
        assertTrue(m.first { it.text.startsWith("address") }.text.endsWith("continued line here"))
        assertTrue(m.none { it.text == "<Media omitted>" })
    }

    @Test fun picksPlansWithContext() {
        val p = WhatsAppChat.pick(WhatsAppChat.parse(android), LocalDateTime.of(2026, 12, 1, 9, 0))
        val texts = p.map { it.text }
        assertTrue(texts.any { "Toit on Saturday" in it })
        assertTrue(texts.any { it.startsWith("address") })
        assertTrue("random chat" !in texts)
    }

    @Test fun readsIosAndMonthFirst() {
        val ios = """
            [11/28/26, 7:05:12 PM] Meera: dinner tomorrow?
            [11/28/26, 7:06:01 PM] Me: yes
            [11/29/26, 9:00:00 AM] Meera: booked for 8 pm
        """.trimIndent()
        val m = WhatsAppChat.parse(ios)
        assertEquals(LocalDateTime.of(2026, 11, 28, 19, 5), m.first().at)
        assertEquals(3, m.size)
    }

    @Test fun namesTheChat() {
        assertEquals("Ravi Kumar", WhatsAppChat.chatName("WhatsApp Chat with Ravi Kumar.txt"))
        assertTrue(WhatsAppChat.text("Ravi", emptyList()).startsWith("WhatsApp chat with Ravi"))
    }
}
