package com.keepsakeai.app

import com.keepsakeai.app.data.local.CaptureSource
import com.keepsakeai.app.data.local.MemoryEntity
import com.keepsakeai.app.places.BucketList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class BucketListTest {
    private fun mem(id: Long, tags: String, lat: Double? = 12.9, created: Long = id) =
        MemoryEntity(id = id, title = "m$id", rawContent = "", aiSummary = "", collectionName = "Journal", source = CaptureSource.TEXT_NOTE,
            tagsCsv = tags, lat = lat, lng = lat?.let { 77.6 }, createdAt = created)

    @Test
    fun onlyOpenPlacesWithCoordinatesAreWatched() {
        fun pinned(m: MemoryEntity) = m.copy(rawContent = BucketList.withSpot(m.rawContent, 12.9, 77.6, "spot"))
        val all = listOf(pinned(mem(1, "to try")), mem(2, "to try"), pinned(mem(3, "to try,ticked off")), pinned(mem(4, "to watch")), mem(5, "food"))
        assertEquals(listOf(1L), BucketList.placesToWatch(all).map { it.id })
    }

    @Test
    fun tickOffAndUndo() {
        val done = BucketList.withDone(mem(1, "to try,cafe"), true)
        assertEquals("to try,cafe,ticked off", done.tagsCsv)
        assertTrue(BucketList.isDone(done))
        assertEquals("to try,cafe", BucketList.withDone(done, false).tagsCsv)
    }

    @Test
    fun cooldownStopsRepeatNudges() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(BucketList.dueForNudge(null, 10 * day))
        assertFalse(BucketList.dueForNudge(9 * day, 10 * day))
        assertTrue(BucketList.dueForNudge(6 * day, 10 * day))
    }

    @Test
    fun weekendWindowIsFridayEveningToSaturdayMorning() {
        fun at(dow: Int, hour: Int) = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, dow); set(Calendar.HOUR_OF_DAY, hour) }
        assertTrue(BucketList.weekendWindow(at(Calendar.FRIDAY, 18)))
        assertTrue(BucketList.weekendWindow(at(Calendar.SATURDAY, 9)))
        assertFalse(BucketList.weekendWindow(at(Calendar.FRIDAY, 10)))
        assertFalse(BucketList.weekendWindow(at(Calendar.SUNDAY, 18)))
    }

    @Test
    fun weekendPickRotates() {
        val list = listOf(mem(1, "to watch", created = 5), mem(2, "to watch", created = 1), mem(3, "to watch,ticked off"), mem(4, "to try"))
        assertEquals(2L, BucketList.weekendPick(list) { null }?.id)
        assertEquals(1L, BucketList.weekendPick(list) { if (it == 2L) 100L else null }?.id)
        assertNull(BucketList.weekendPick(listOf(mem(3, "to watch,ticked off"))) { null })
    }
}
