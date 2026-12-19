package com.keepsakeai.app.people

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.data.preferences.Entity

/**
 * People come from what you write and who you're with, never from bank, UPI or receipt messages: a payee is a name
 * and an amount, and trove doesn't move money. Transactions only feed Spend. Pure and unit-tested.
 */
object PayeeRules {
    /** A card about a payment: a receipt, an order or a money message. */
    fun isPayment(m: MemoryEntity): Boolean = m.collectionName == "Receipts"

    /** Should a person, place, project or organisation named in a card of this kind be kept? */
    fun keepMention(type: String, source: CaptureSource, payment: Boolean): Boolean = when {
        source == CaptureSource.UPI_MESSAGE -> false
        !payment -> true
        source == CaptureSource.EMAIL -> false
        // A payment screenshot names a payee, not someone you know; the place can still be worth keeping.
        source == CaptureSource.SCREENSHOT_OCR -> type == "place" || type == "project"
        // Your own note or photo ("dinner with Ravi at Toit, ₹2,400") keeps everyone in it.
        else -> true
    }

    fun keepMention(type: String, m: MemoryEntity): Boolean = keepMention(type, m.source, isPayment(m))

    /**
     * Drops mentions that came from payment cards. An entity left with nothing is removed, unless [keep] says
     * otherwise (one you added yourself or linked to a contact). Cards not in [memories] are left alone.
     */
    fun prune(entities: List<Entity>, memories: Map<Long, MemoryEntity>, keep: (Entity) -> Boolean = { false }): List<Entity> =
        entities.mapNotNull { e ->
            val drop = e.memoryIds.filter { id -> memories[id]?.let { !keepMention(e.type, it) } == true }.toSet()
            if (drop.isEmpty()) return@mapNotNull e
            val left = e.copy(memoryIds = e.memoryIds - drop, notes = e.notes.filterNot { it.memoryId in drop })
            if (left.memoryIds.isEmpty() && !keep(e)) null else left
        }
}
