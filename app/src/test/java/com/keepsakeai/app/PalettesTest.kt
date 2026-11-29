package com.keepsakeai.app

import com.keepsakeai.app.ui.theme.Palettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PalettesTest {
    @Test fun chaiIsPickableAndSaved() {
        assertEquals(listOf("lagoon", "harbour", "chai"), Palettes.all.map { it.id })
        assertEquals(Palettes.Chai, Palettes.byId("chai"))
        assertEquals(Palettes.Lagoon, Palettes.byId("nope"))
    }

    @Test fun onlyChaiSteams() {
        assertTrue(Palettes.Chai.steam)
        assertFalse(Palettes.Lagoon.steam || Palettes.Harbour.steam)
    }
}
