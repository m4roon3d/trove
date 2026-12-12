package com.keepsakeai.app

import com.keepsakeai.app.data.local.IntentEntity
import com.keepsakeai.app.intents.engine.IntentKinds.Nudge
import com.keepsakeai.app.intents.engine.NudgeRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class NudgeRouterTest {
    private val ms = 1_800_000_000_000L
    private var nextId = 1L
    private fun i(kind: String, subject: String, nudged: Long? = null, status: String = "open", person: String? = null) =
        IntentEntity(id = nextId++, dedupeKey = "$kind|$subject", kind = kind, subject = subject, status = status, lastNudgedAt = nudged, person = person, createdAt = ms - 1000)

    private val list = listOf(
        i("watch", "Dune Part Three"), i("try_place", "Toit"), i("read", "Tomorrow and Tomorrow"),
        i("habit", "Run 3x a week"), i("goal", "Save for Japan"), i("call", "Amma", person = "Amma"),
        i("watch", "The Bear", nudged = ms - 86_400_000L),
    )
    private val saturday = LocalDateTime.of(2026, 12, 12, 10, 0)
    private val monday = LocalDateTime.of(2026, 12, 14, 9, 0)
    private val tuesdayEvening = LocalDateTime.of(2026, 12, 15, 17, 0)

    @Test fun weekendPicksTwoDifferentKindsAndSkipsRecentlyNudged() {
        val p = NudgeRouter.plan(list, saturday, ms, false, emptySet(), 0).single()
        assertEquals(Nudge.WEEKEND, p.style)
        assertEquals(2, p.intents.size)
        assertEquals(2, p.intents.map { it.kind }.distinct().size)
        assertTrue(p.intents.none { it.subject == "The Bear" })
    }

    @Test fun mondayChecksInOnOngoingThings() {
        val p = NudgeRouter.plan(list, monday, ms, false, emptySet(), 0).single()
        assertEquals(Nudge.WEEKLY, p.style)
        assertEquals(setOf("habit", "goal"), p.intents.map { it.kind }.toSet())
    }

    @Test fun freeEveningPrefersAPersonToCall() {
        val p = NudgeRouter.plan(list, tuesdayEvening, ms, true, emptySet(), 0).single()
        assertEquals("call", p.intents.single().kind)
        assertTrue(NudgeRouter.plan(list, tuesdayEvening, ms, false, emptySet(), 0).isEmpty())
    }

    @Test fun capsQuietHoursAndUsedSlots() {
        assertTrue(NudgeRouter.plan(list, saturday, ms, false, emptySet(), NudgeRouter.DAILY_CAP).isEmpty())
        assertTrue(NudgeRouter.plan(list, saturday.withHour(23), ms, false, emptySet(), 0).isEmpty())
        val slot = NudgeRouter.plan(list, saturday, ms, false, emptySet(), 0).single().slot
        assertTrue(NudgeRouter.plan(list, saturday.plusDays(1), ms, false, setOf(slot), 0).isEmpty())
    }

    @Test fun snoozedAndDoneAreSkipped() {
        val only = listOf(i("watch", "X", status = "snoozed"), i("read", "Y", status = "done"))
        assertTrue(NudgeRouter.plan(only, saturday, ms, false, emptySet(), 0).isEmpty())
    }

    @Test fun aiWordingFallsBackPerItem() {
        val w = NudgeRouter.parse("""```json {"n":[{"title":"Toit this Saturday?","text":"Open till 11:30pm."},{"title":"","text":""}]} ```""", 2)
        assertEquals("Toit this Saturday?" to "Open till 11:30pm.", w[0])
        assertNull(w[1])
        assertEquals(listOf(null, null), NudgeRouter.parse("nope", 2))
    }
}
