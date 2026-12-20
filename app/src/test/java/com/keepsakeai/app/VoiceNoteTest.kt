package com.keepsakeai.app

import com.keepsakeai.app.voice.VoiceNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceNoteTest {
    @Test fun clockAndText() {
        assertEquals("0:07", VoiceNote.clock(7))
        assertEquals("2:05", VoiceNote.clock(125))
        val t = VoiceNote.text("  call Ravi on Friday about the trip ")
        assertTrue(t.startsWith("Voice note · "))
        assertTrue(t.endsWith("\n\ncall Ravi on Friday about the trip"))
    }
}
