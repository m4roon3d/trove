package com.keepsakeai.app

import com.keepsakeai.app.weather.LiveNow
import com.keepsakeai.app.weather.Now
import com.keepsakeai.app.weather.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LiveNowTest {
    private val obs = 1_800_000_000L
    private val json = """{"location":{"name":"Yercaud"},"current":{"last_updated_epoch":$obs,"temp_c":17.3,"is_day":1,
        "condition":{"text":"Light rain shower","code":1240},"wind_kph":9.4,"wind_degree":210,"precip_mm":0.4,"humidity":91,"feelslike_c":16.8}}"""
    private val model = Weather("Yercaud", 0L, Now(21.0, 21.0, 70, 5.0, 180, 2, true, 0.0), emptyList(), emptyList(), null, "ecmwf_ifs")

    @Test fun parsesReadingAndMapsCondition() {
        val r = LiveNow.parse(json)!!
        assertEquals(17.3, r.now.temp, 0.01)
        assertEquals(91, r.now.humidity)
        assertEquals(80, r.now.code)
        assertEquals(obs * 1000, r.observedAt)
    }

    @Test fun recentReadingReplacesModelNow() {
        val w = LiveNow.apply(model, LiveNow.parse(json), nowMs = obs * 1000 + 20 * 60_000)
        assertEquals(17.3, w.now.temp, 0.01)
        assertEquals(obs * 1000, w.liveAt)
    }

    @Test fun oldOrImplausibleReadingsAreIgnored() {
        assertSame(model, LiveNow.apply(model, LiveNow.parse(json), nowMs = obs * 1000 + 3 * 3_600_000))
        val hot = LiveNow.parse(json.replace("\"temp_c\":17.3", "\"temp_c\":45.0"))
        assertSame(model, LiveNow.apply(model, hot, nowMs = obs * 1000))
        assertNull(LiveNow.parse("""{"error":{"code":2006,"message":"API key is invalid."}}"""))
    }

    @Test fun codesMap() {
        assertEquals(0, LiveNow.wmo(1000))
        assertEquals(95, LiveNow.wmo(1276))
        assertEquals(45, LiveNow.wmo(1135))
        assertEquals(63, LiveNow.wmo(1189))
    }
}
