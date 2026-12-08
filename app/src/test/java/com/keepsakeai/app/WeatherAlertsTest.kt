package com.keepsakeai.app

import com.keepsakeai.app.weather.Day
import com.keepsakeai.app.weather.Hour
import com.keepsakeai.app.weather.Now
import com.keepsakeai.app.weather.Weather
import com.keepsakeai.app.weather.WeatherAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class WeatherAlertsTest {
    private val now = LocalDateTime.of(2026, 12, 8, 13, 10)

    private fun weather(
        hours: List<Hour>, nowCode: Int = 2, days: List<Day> = listOf(day(now.toLocalDate()), day(now.toLocalDate().plusDays(1))),
    ) = Weather("Jayanagar, Bengaluru", 0L, Now(26.0, 27.0, 60, 10.0, 90, nowCode, true, 0.0), hours, days, null, "ecmwf_ifs")

    private fun day(d: LocalDate, max: Double = 29.0, chance: Int? = 10, mm: Double = 0.0, code: Int = 2) =
        Day(d, code, max, 18.0, chance, mm, 6.0, null, null, 12.0)

    private fun hours(edit: (Int) -> Hour? = { null }) = (0 until 24).map { i ->
        edit(i) ?: Hour(now.withMinute(0).plusHours(i.toLong()), 26.0, 10, 2, true)
    }

    @Test fun calmDayHasNoAlerts() {
        assertTrue(WeatherAlerts.fromForecast(weather(hours()), now).isEmpty())
    }

    @Test fun rainSoonWarnsOnceWithTheHour() {
        val w = weather(hours { i -> if (i == 3) Hour(now.withMinute(0).plusHours(3), 24.0, 80, 61, true, rainMm = 1.2) else null })
        val a = WeatherAlerts.fromForecast(w, now).single()
        assertEquals("Rain likely around 4 pm", a.title)
        assertEquals(false, a.severe)
        // The same hour block gives the same key, so it's only notified once.
        assertEquals(a.key, WeatherAlerts.fromForecast(w, now.plusMinutes(20)).single().key)
    }

    @Test fun noRainAlertWhileItIsAlreadyRaining() {
        val w = weather(hours { i -> if (i == 2) Hour(now.withMinute(0).plusHours(2), 24.0, 80, 61, true, rainMm = 1.0) else null }, nowCode = 63)
        assertTrue(WeatherAlerts.fromForecast(w, now).isEmpty())
    }

    @Test fun stormAndHeavyRainAreSevere() {
        val w = weather(hours { i ->
            when (i) {
                2 -> Hour(now.withMinute(0).plusHours(2), 24.0, 90, 95, true, rainMm = 4.0)
                3 -> Hour(now.withMinute(0).plusHours(3), 23.0, 90, 65, true, rainMm = 12.0)
                else -> null
            }
        })
        val titles = WeatherAlerts.fromForecast(w, now).map { it.title }
        assertEquals(listOf("Thunderstorm around 3 pm", "Heavy rain around 4 pm"), titles)
    }

    @Test fun eveningHeadsUpForAWetTomorrow() {
        val evening = now.withHour(19)
        val w = weather(hours(), days = listOf(day(evening.toLocalDate()), day(evening.toLocalDate().plusDays(1), chance = 85, mm = 14.0, code = 63)))
        assertEquals(listOf("Rain likely tomorrow"), WeatherAlerts.fromForecast(w, evening).map { it.title })
        assertTrue(WeatherAlerts.fromForecast(w, now).isEmpty()) // not at 1 pm
    }

    @Test fun heatAndWind() {
        val w = weather(
            hours { i -> if (i == 5) Hour(now.withMinute(0).plusHours(5), 39.0, 0, 0, true, gust = 72.0) else null },
            days = listOf(day(now.toLocalDate(), max = 41.4)),
        )
        val titles = WeatherAlerts.fromForecast(w, now).map { it.title }
        assertTrue("Strong winds around 6 pm" in titles)
        assertTrue("Very hot today: up to 41°" in titles)
    }

    @Test fun officialFeedMatchesWhereYouAre() {
        val pub = now.atOffset(ZoneOffset.UTC).minusHours(2).format(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
        val old = now.atOffset(ZoneOffset.UTC).minusDays(3).format(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
        val xml = """
            <rss><channel>
            <item><title>Thunderstorm with lightning likely over Bangalore Urban, Ramanagara in next 3 hours.</title><link>FetchXMLFile?identifier=111</link><pubDate>$pub</pubDate></item>
            <item><title>Dense fog alert for Amritsar &amp; Bathinda</title><link>FetchXMLFile?identifier=222</link><pubDate>$pub</pubDate></item>
            <item><title>Heavy rain over Bengaluru</title><link>FetchXMLFile?identifier=333</link><pubDate>$old</pubDate></item>
            </channel></rss>
        """.trimIndent()
        val items = WeatherAlerts.parseFeed(xml)
        assertEquals(3, items.size)
        assertEquals("Dense fog alert for Amritsar & Bathinda", items[1].title)
        val names = WeatherAlerts.areaNames("Jayanagar, Bengaluru")
        assertTrue("bangalore" in names)
        val nowMs = now.toInstant(ZoneOffset.UTC).toEpochMilli()
        val official = WeatherAlerts.officialFor(items, names, nowMs)
        assertEquals(listOf("sachet_111"), official.map { it.key }) // Bangalore matches; old and other-state items don't
        assertTrue(official.single().official)
        assertEquals("https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=111", official.single().link)
    }
}
