package com.keepsakeai.app

import com.keepsakeai.app.widget.WidgetLook
import com.keepsakeai.app.widget.WidgetStyle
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

    @Test fun styleChoices() {
        assertEquals(true, WidgetStyle(tint = WidgetStyle.TINT_BLACK).useLightText)
        assertEquals(false, WidgetStyle(tint = WidgetStyle.TINT_WHITE).useLightText)
        assertEquals(false, WidgetStyle(tint = WidgetStyle.TINT_THEME, text = WidgetStyle.TEXT_DARK).useLightText)
        val s = WidgetStyle(show = WidgetStyle.SHOW_ALL and WidgetStyle.SHOW_SPEND.inv())
        assertEquals(false, s.shows(WidgetStyle.SHOW_SPEND))
        assertEquals(true, s.shows(WidgetStyle.SHOW_WEATHER))
        assertEquals(34, WidgetStyle(corners = 2).radiusDp)
    }
}
