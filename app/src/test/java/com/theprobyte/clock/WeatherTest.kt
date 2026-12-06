package com.theprobyte.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Open-Meteo's answer, as it comes with `timeformat=unixtime`, read into what the weather room shows. */
class WeatherTest {
    private val body = """
        {"latitude":39.77,"longitude":-86.16,"timezone":"America/Indiana/Indianapolis",
         "current_units":{"time":"unixtime","temperature_2m":"°F","wind_speed_10m":"mp/h"},
         "current":{"time":1796558400,"temperature_2m":31.4,"apparent_temperature":24.6,"weather_code":71,"is_day":0,
                    "wind_speed_10m":9.8,"relative_humidity_2m":81},
         "hourly":{"time":[1796558400,1796562000,1796565600],"temperature_2m":[31.4,30.6,29.5],
                   "weather_code":[71,73,3],"precipitation_probability":[60,75,20],"is_day":[0,0,1]},
         "daily":{"time":[1796533200,1796619600],"weather_code":[73,2],"temperature_2m_max":[35.2,40.9],
                  "temperature_2m_min":[27.8,25.1],"precipitation_probability_max":[80,5],
                  "sunrise":[1796560260,1796646720],"sunset":[1796594460,1796680860]}}
    """.trimIndent()

    @Test fun readsNowHoursAndDays() {
        val f = Weather.parse(body, 42L)
        assertEquals(42L, f.got)
        assertTrue(f.fahrenheit)
        assertTrue(f.mph)
        assertEquals(31, f.now.temp)
        assertEquals(25, f.now.feels)
        assertEquals(71, f.now.code)
        assertFalse(f.now.day)
        assertEquals(10, f.now.wind)
        assertEquals(81, f.now.humidity)
        assertEquals(3, f.hours.size)
        assertEquals(1796562000_000L, f.hours[1].at)
        assertEquals(75, f.hours[1].rain)
        assertTrue(f.hours[2].day)
        assertEquals(2, f.days.size)
        assertEquals(35, f.days[0].high)
        assertEquals(28, f.days[0].low)
        assertEquals(80, f.days[0].rain)
        assertEquals(1796560260_000L, f.days[0].rise)
    }

    @Test fun celsiusWhenSaid() {
        val f = Weather.parse(body.replace("°F", "°C").replace("mp/h", "km/h"), 0L)
        assertFalse(f.fahrenheit)
        assertFalse(f.mph)
    }

    @Test fun skiesAndWords() {
        assertEquals(Weather.Sky.CLEAR, Weather.sky(0))
        assertEquals(Weather.Sky.SNOW, Weather.sky(71))
        assertEquals(Weather.Sky.STORM, Weather.sky(95))
        assertEquals(Weather.Sky.RAIN, Weather.sky(81))
        assertEquals("Clear", Weather.words(0, day = false))
        assertEquals("Sunny", Weather.words(0))
        assertEquals("Light snow", Weather.words(71))
    }

    @Test fun theHourNearAnAlarm() {
        val f = Weather.parse(body, 0L)
        assertEquals(31, Weather.hourAt(f, 1796562000_000L + 20 * 60_000L)?.temp)
        assertNull(Weather.hourAt(f, 1796565600_000L + 3 * 3600_000L))
    }
}
