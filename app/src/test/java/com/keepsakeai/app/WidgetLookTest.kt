package com.keepsakeai.app

import com.keepsakeai.app.widget.WidgetLook
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetLookTest {
    @Test fun opacityStepsDownThenWrapsToSolid() {
        assertEquals(80, WidgetLook.nextOpacity(100))
        assertEquals(40, WidgetLook.nextOpacity(55))
        assertEquals(0, WidgetLook.nextOpacity(20))
        assertEquals(100, WidgetLook.nextOpacity(0))
    }

    @Test fun skies() {
        assertEquals("☀️", WidgetLook.emoji(0, true))
        assertEquals("🌙", WidgetLook.emoji(0, false))
        assertEquals("⛈️", WidgetLook.emoji(95, true))
    }
}
