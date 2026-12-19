package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.Entity
import com.keepsakeai.app.data.preferences.EntityNote
import com.keepsakeai.app.people.PayeeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PayeeRulesTest {
    private fun card(id: Long, source: CaptureSource, collection: String = "Journal") =
        MemoryEntity(id = id, title = "m$id", rawContent = "", aiSummary = "", collectionName = collection, source = source)

    @Test
    fun moneyMessagesNeverMakePeople() {
        assertFalse(PayeeRules.keepMention("person", CaptureSource.UPI_MESSAGE, payment = true))
        assertFalse(PayeeRules.keepMention("org", CaptureSource.UPI_MESSAGE, payment = false))
        assertFalse(PayeeRules.keepMention("person", CaptureSource.EMAIL, payment = true))
        assertFalse(PayeeRules.keepMention("person", CaptureSource.SCREENSHOT_OCR, payment = true))
        assertTrue(PayeeRules.keepMention("place", CaptureSource.SCREENSHOT_OCR, payment = true))
    }

    @Test
    fun yourOwnNotesKeepEveryone() {
        assertTrue(PayeeRules.keepMention("person", CaptureSource.TEXT_NOTE, payment = true))
        assertTrue(PayeeRules.keepMention("person", CaptureSource.EMAIL, payment = false))
        assertTrue(PayeeRules.keepMention("person", CaptureSource.CAMERA_SCAN, payment = false))
    }

    @Test
    fun pruneDropsPayeeOnlyPeopleAndKeepsRealOnes() {
        val cards = listOf(
            card(1, CaptureSource.UPI_MESSAGE, "Receipts"),
            card(2, CaptureSource.TEXT_NOTE),
            card(3, CaptureSource.EMAIL, "Receipts"),
        ).associateBy { it.id }
        val payee = Entity("Suresh K", "person", listOf(EntityNote(1, "paid ₹400", 1)), listOf(1))
        val friend = Entity("Ravi", "person", listOf(EntityNote(1, "paid ₹900", 1), EntityNote(2, "dinner at Toit", 2)), listOf(1, 2))
        val shop = Entity("Amazon", "org", listOf(EntityNote(3, "order", 3)), listOf(3))
        val linked = Entity("Meera", "person", emptyList(), listOf(1))
        val gone = Entity("Old", "person", emptyList(), listOf(99))

        val out = PayeeRules.prune(listOf(payee, friend, shop, linked, gone), cards, keep = { it.name == "Meera" })

        assertEquals(listOf("Ravi", "Meera", "Old"), out.map { it.name })
        val ravi = out.first { it.name == "Ravi" }
        assertEquals(listOf(2L), ravi.memoryIds)
        assertEquals(listOf("dinner at Toit"), ravi.notes.map { it.note })
    }
}
