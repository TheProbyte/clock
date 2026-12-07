package com.theprobyte.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

/** Alarms kept and read back, days in words, timers and the stopwatch. */
class ModelTest {
    @Test fun alarmJsonRoundTrip() {
        val a = Alarm(42L, 6, 5, Days.WEEKDAYS, "Wake up", true, "made:dawn", "Dawn", 15, false, true, 123L, 456L)
        val b = Alarm.fromJson(a.toJson())
        assertEquals(a.toJson().toString(), b.toJson().toString())
    }

    @Test fun unreadableAlarmsAreLeftOut() {
        val list = Alarm.listFromJson("""[{"id":1,"h":6,"m":30},{"nonsense":true},"x"]""")
        assertEquals(1, list.size)
        assertEquals(6, list[0].hour)
        assertTrue(Alarm.listFromJson("not json").isEmpty())
    }

    @Test fun daysInWords() {
        assertEquals("Every day", Days.words(Days.EVERY))
        assertEquals("Weekdays", Days.words(Days.WEEKDAYS))
        assertEquals("Weekends", Days.words(Days.WEEKEND))
        assertEquals("Every Monday", Days.words(Days.bit(DayOfWeek.MONDAY)))
        val mwf = Days.bit(DayOfWeek.MONDAY) or Days.bit(DayOfWeek.WEDNESDAY) or Days.bit(DayOfWeek.FRIDAY)
        assertEquals("Mon, Wed and Fri", Days.words(mwf))
        // A week starting on Sunday puts Sunday first.
        val sunTue = Days.bit(DayOfWeek.SUNDAY) or Days.bit(DayOfWeek.TUESDAY)
        assertEquals("Sun and Tue", Days.words(sunTue, start = 7))
        assertEquals("Tue and Sun", Days.words(sunTue, start = 1))
        fun of(vararg d: DayOfWeek) = d.fold(0) { acc, x -> acc or Days.bit(x) }
        // 3 or more days in a row read as a stretch.
        assertEquals("Mon–Thu", Days.words(of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)))
        assertEquals("Mon and Tue", Days.words(of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)))
        assertEquals("Mon–Wed and Fri", Days.words(of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)))
        assertEquals("Mon, Tue and Thu–Sat", Days.words(of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)))
        // Round the week's end, read from where the stretch starts.
        assertEquals("Fri–Mon", Days.words(of(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY, DayOfWeek.MONDAY)))
        assertEquals("Sun–Tue", Days.words(of(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY), start = 7))
        assertEquals("Sun–Tue", Days.words(of(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY), start = 1))
        assertEquals("Tue–Sun", Days.words(Days.EVERY and Days.bit(DayOfWeek.MONDAY).inv()))
    }

    @Test fun weekOrder() {
        assertEquals(DayOfWeek.SUNDAY, Days.order(7).first())
        assertEquals(DayOfWeek.SATURDAY, Days.order(7).last())
        assertEquals(DayOfWeek.MONDAY, Days.order(1).first())
    }

    @Test fun calendarDaysFromOtherApps() {
        // Calendar.SUNDAY = 1, MONDAY = 2 … SATURDAY = 7.
        assertEquals(Days.bit(DayOfWeek.SUNDAY), Intents.daysFrom(listOf(1)))
        assertEquals(Days.WEEKDAYS, Intents.daysFrom(listOf(2, 3, 4, 5, 6)))
        assertEquals(Days.WEEKEND, Intents.daysFrom(listOf(7, 1)))
        assertEquals(0, Intents.daysFrom(null))
    }

    @Test fun timerCountsPausesAndAddsAMinute() {
        val t = Timer(1L, "Pasta", 600_000L)
        t.start(1_000L, 50_000L)
        assertEquals(600_000L, t.remaining(1_000L))
        assertEquals(400_000L, t.remaining(201_000L))
        t.pause(201_000L)
        assertFalse(t.running)
        assertEquals(400_000L, t.remaining(999_999L))
        t.start(300_000L, 400_000L)
        assertEquals(700_000L, t.endsAt)
        t.addMinute(300_000L, 400_000L)
        assertEquals(460_000L, t.remaining(300_000L))
        t.reset()
        assertEquals(600_000L, t.remaining(0L))
    }

    @Test fun timerAfterARestart() {
        // The phone's time since start begins again at 0 after a restart: the wall clock carries it.
        val t = Timer(1L, "", 600_000L)
        t.start(5_000_000L, 1_000_000_000L)
        t.afterRestart(10_000L, 1_000_100_000L)
        assertEquals(500_000L, t.remaining(10_000L))
    }

    @Test fun timerJsonRoundTrip() {
        val t = Timer(7L, "Tea", 240_000L).apply { start(100L, 200L) }
        val u = Timer.fromJson(t.toJson())
        assertEquals(t.toJson().toString(), u.toJson().toString())
    }

    @Test fun stopwatchLapsAndExtremes() {
        val s = Stopwatch()
        s.start(1_000L, 0L)
        s.lap(61_000L)      // 60 s
        s.lap(106_000L)     // 45 s
        assertNull(s.extremes())   // only with 3 or more
        s.lap(176_000L)     // 70 s
        assertEquals(listOf(60_000L, 45_000L, 70_000L), s.splits())
        assertEquals(1 to 2, s.extremes())
        s.pause(200_000L)
        assertEquals(199_000L, s.total(999_999L))
        s.start(300_000L, 0L)
        assertEquals(209_000L, s.total(310_000L))
        val back = Stopwatch.fromJson(s.toJson())
        assertEquals(s.toJson().toString(), back.toJson().toString())
        s.reset()
        assertEquals(0L, s.total(400_000L))
        assertTrue(s.laps.isEmpty())
    }

    @Test fun stopwatchAfterARestart() {
        val s = Stopwatch()
        s.start(9_000_000L, 2_000_000_000L)
        s.lap(9_030_000L)
        // Restarted 100 s of wall time later, with the phone's time since start back near 0.
        s.afterRestart(5_000L, 2_000_100_000L)
        assertEquals(100_000L, s.total(5_000L))
        assertEquals(listOf(30_000L), s.laps)
    }

    @Test fun equalLapsMarkNothing() {
        val s = Stopwatch()
        s.start(0L, 0L)
        s.lap(10_000L); s.lap(20_000L); s.lap(30_000L)
        assertNull(s.extremes())
    }
}
