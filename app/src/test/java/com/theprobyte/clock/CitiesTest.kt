package com.theprobyte.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The world clock's cities: real zones, unique ids, day or night, hours apart. */
class CitiesTest {
    private fun at(zone: String, y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), ZoneId.of(zone)).toInstant().toEpochMilli()

    @Test fun everyZoneIsRealAndEveryIdOnce() {
        for (c in Cities.ALL) ZoneId.of(c.zone)
        assertEquals(Cities.ALL.size, Cities.ALL.map { it.id }.toSet().size)
    }

    @Test fun dayAndNight() {
        val london = Cities.byId(Cities.find("london").first().id)!!
        assertEquals(Cities.Light.DAY, Cities.light(london, at("Europe/London", 2025, 6, 21, 13, 0)))
        assertEquals(Cities.Light.NIGHT, Cities.light(london, at("Europe/London", 2025, 12, 21, 1, 0)))
        // Mid-December, 4:30 in the afternoon: the sun has just set.
        assertEquals(Cities.Light.DUSK, Cities.light(london, at("Europe/London", 2025, 12, 15, 16, 20)))
        val sydney = Cities.find("sydney").first()
        assertEquals(Cities.Light.DAY, Cities.light(sydney, at("Australia/Sydney", 2025, 12, 21, 19, 30)))
        // Reykjavík at midsummer midnight: the sun only just dips.
        val rey = Cities.find("reykjavik").first()
        assertTrue(Cities.sunHeight(at("Atlantic/Reykjavik", 2025, 6, 21, 0, 0), rey.lat, rey.lon) > -6)
    }

    @Test fun hoursApart() {
        val ms = at("UTC", 2025, 1, 15, 12, 0)
        assertEquals("Same time", Cities.apart(ms, ZoneId.of("Europe/London"), ZoneId.of("Europe/London")))
        assertEquals("9 h ahead", Cities.apart(ms, ZoneId.of("Asia/Tokyo"), ZoneId.of("Europe/London")))
        assertEquals("5 h behind", Cities.apart(ms, ZoneId.of("America/New_York"), ZoneId.of("Europe/London")))
        assertEquals("5 h 30 min ahead", Cities.apart(ms, ZoneId.of("Asia/Kolkata"), ZoneId.of("Europe/London")))
        assertEquals("30 min ahead", Cities.apart(ms, ZoneId.of("Asia/Kolkata"), ZoneId.of("Asia/Karachi")))
    }

    @Test fun forgivingSearch() {
        assertEquals("São Paulo", Cities.find("sao pa").first().name)
        assertEquals("Bogotá", Cities.find("BOGOTA").first().name)
        assertTrue(Cities.find("japan").any { it.name == "Tokyo" })
        assertEquals("New York", Cities.find("new y").first().name)
    }

    @Test fun indianapolisIsHereAndFound() {
        assertEquals("Indianapolis", Cities.find("indianapolis").first().name)
        assertTrue(Cities.find("indiana").any { it.name == "Fort Wayne" })
        assertEquals("Indianapolis", Cities.here(ZoneId.of("America/Indiana/Indianapolis")).name)
        assertEquals("Chicago", Cities.here(ZoneId.of("America/Chicago")).name)
        // A zone with no city of its own still has somewhere to stand.
        assertEquals("here", Cities.here(ZoneId.of("Asia/Yakutsk")).id)
    }

    @Test fun sunriseAndSunset() {
        val indy = ZoneId.of("America/Indiana/Indianapolis")
        // Midsummer in Indianapolis: up about 6:16, down about 9:16 in the evening.
        val (rise, set) = Cities.sunTimes(java.time.LocalDate.of(2025, 6, 21), 39.77, -86.16, indy)!!
        assertTrue("rise $rise", rise in 371..381)
        assertTrue("set $set", set in 1271..1281)
        // Midwinter: about 8:04 and 5:23.
        val (wr, ws) = Cities.sunTimes(java.time.LocalDate.of(2025, 12, 21), 39.77, -86.16, indy)!!
        assertTrue("rise $wr", wr in 479..489)
        assertTrue("set $ws", ws in 318 + 720..328 + 720)
        // Tromsø in midwinter: no sunrise at all.
        assertEquals(null, Cities.sunTimes(java.time.LocalDate.of(2025, 12, 21), 69.65, 18.96, ZoneId.of("Europe/Oslo")))
    }

    @Test fun californiaFindsItsCities() {
        assertEquals("Fresno", Cities.find("fresno ca").first().name)
        val ca = Cities.find("california").map { it.name }
        assertTrue(ca.containsAll(listOf("Fresno", "Los Angeles", "San Francisco", "Sacramento", "San Diego")))
    }

    @Test fun yourCityCountsOnlyOnTheSameClock() {
        val ms = java.time.ZonedDateTime.of(2026, 7, 1, 12, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        // Indiana and New York keep the same clock all year; Phoenix doesn't change it, so it's not New York's.
        assertTrue(Cities.sameClock(ZoneId.of("America/Indiana/Indianapolis"), ZoneId.of("America/New_York"), ms))
        assertFalse(Cities.sameClock(ZoneId.of("America/Phoenix"), ZoneId.of("America/Denver"), ms))
        assertFalse(Cities.sameClock(ZoneId.of("Europe/London"), ZoneId.of("America/New_York"), ms))
        assertTrue(Cities.sameClock(ZoneId.of("Europe/Paris"), ZoneId.of("Europe/Paris"), ms))
    }
}
