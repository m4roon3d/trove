package com.keepsakeai.app

import com.keepsakeai.app.ui.theme.Palettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PalettesTest {
    @Test fun chaiIsPickableAndSaved() {
        assertEquals(listOf("lagoon", "harbour", "chai", "scrapbook", "arcade", "monsoon", "stargazer", "bazaar", "porcelain", "onyx", "sage", "mist"), Palettes.all.map { it.id })
        assertEquals(Palettes.Chai, Palettes.byId("chai"))
        assertEquals(Palettes.Lagoon, Palettes.byId("nope"))
    }

    @Test fun onlyChaiSteams() {
        assertTrue(Palettes.Chai.steam)
        assertFalse(Palettes.Lagoon.steam || Palettes.Harbour.steam)
    }

    @Test fun eachPlayfulThemeHasItsTouch() {
        assertTrue(Palettes.Scrapbook.scrapbook && Palettes.Scrapbook.backdrop == com.keepsakeai.app.ui.theme.Backdrop.PAPER && Palettes.Scrapbook.headingFont != null)
        assertTrue(Palettes.Arcade.arcade)
        assertEquals(com.keepsakeai.app.ui.theme.Backdrop.RAIN, Palettes.Monsoon.backdrop)
        assertEquals(com.keepsakeai.app.ui.theme.Backdrop.STARS, Palettes.Stargazer.backdrop)
        assertEquals(com.keepsakeai.app.ui.theme.Backdrop.BUNTING, Palettes.Bazaar.backdrop)
        assertEquals(com.keepsakeai.app.ui.theme.Backdrop.NONE, Palettes.Lagoon.backdrop)
        assertEquals(Palettes.all.size, Palettes.all.map { it.id }.toSet().size)
    }

    @Test fun arcadeXp() {
        val xp = com.keepsakeai.app.ui.components.Xp
        assertEquals(170, xp.points(done = 3, open = 2))
        assertEquals(1, xp.level(249))
        assertEquals(2, xp.level(250))
        assertEquals(0.5f, xp.intoLevel(375), 0.001f)
    }
}
