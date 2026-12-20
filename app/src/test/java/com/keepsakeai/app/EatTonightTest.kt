package com.keepsakeai.app

import com.keepsakeai.app.agent.EatTonight
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class EatTonightTest {
    @Test fun eveningsOnly() {
        assertTrue(EatTonight.inWindow(LocalTime.of(17, 0)))
        assertTrue(EatTonight.inWindow(LocalTime.of(21, 59)))
        assertFalse(EatTonight.inWindow(LocalTime.of(16, 59)))
        assertFalse(EatTonight.inWindow(LocalTime.of(22, 0)))
    }

    @Test fun promptNamesCompanyAndAsksForThree() {
        val p = EatTonight.prompt(listOf("Ravi"), LocalTime.of(19, 5))
        assertTrue("19:05" in p && "Ravi" in p && "exactly 3 picks" in p)
    }
}
