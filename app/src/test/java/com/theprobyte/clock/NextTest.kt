package com.theprobyte.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** When alarms ring next: repeats, skip once, snooze, the clocks changing both ways, time zones and month ends. */
class NextTest {
    private val london = ZoneId.of("Europe/London")
    private val ny = ZoneId.of("America/New_York")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    private fun at(zone: ZoneId, y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), zone).toInstant().toEpochMilli()

    private fun local(ms: Long, zone: ZoneId) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()

    private fun alarm(h: Int, m: Int, days: Int = 0) = Alarm(1L, h, m, days)

    @Test fun onceLaterToday() {
        // Monday 3 March 2025, 5:00; a one-off at 6:30 rings today.
        val now = at(london, 2025, 3, 3, 5, 0)
        assertEquals(at(london, 2025, 3, 3, 6, 30), Next.ring(alarm(6, 30), now, london))
    }

    @Test fun onceAlreadyPassedIsTomorrow() {
        val now = at(london, 2025, 3, 3, 7, 0)
        assertEquals(at(london, 2025, 3, 4, 6, 30), Next.ring(alarm(6, 30), now, london))
    }

    @Test fun exactlyNowIsTomorrow() {
        // At 6:30:00 the 6:30 ring is the one happening now: the next is tomorrow's.
        val now = at(london, 2025, 3, 3, 6, 30)
        assertEquals(at(london, 2025, 3, 4, 6, 30), Next.ring(alarm(6, 30), now, london))
    }

    @Test fun offNeverRings() {
        val a = alarm(6, 30).apply { on = false }
        assertNull(Next.ring(a, at(london, 2025, 3, 3, 5, 0), london))
    }

    @Test fun weekdaysSkipTheWeekend() {
        // Friday 7 March 2025, 7:00: the next weekday 6:30 is Monday the 10th.
        val now = at(london, 2025, 3, 7, 7, 0)
        assertEquals(at(london, 2025, 3, 10, 6, 30), Next.ring(alarm(6, 30, Days.WEEKDAYS), now, london))
    }

    @Test fun oneDayAWeek() {
        // Wednesdays only, from a Wednesday after the time: a week on.
        val now = at(london, 2025, 3, 5, 9, 0)
        val a = alarm(8, 0, Days.bit(DayOfWeek.WEDNESDAY))
        assertEquals(at(london, 2025, 3, 12, 8, 0), Next.ring(a, now, london))
    }

    @Test fun skipPassesOverOneRingOnly() {
        val now = at(london, 2025, 3, 3, 5, 0)    // Monday
        val a = alarm(6, 30, Days.WEEKDAYS)
        a.skip = Next.occurrence(a, now, london)!!
        assertEquals(at(london, 2025, 3, 3, 6, 30), a.skip)
        assertEquals(at(london, 2025, 3, 4, 6, 30), Next.ring(a, now, london))
        // Once the skipped time has passed, it rings as usual.
        assertEquals(at(london, 2025, 3, 5, 6, 30), Next.ring(a, at(london, 2025, 3, 4, 7, 0), london))
    }

    @Test fun skipOverAWeekend() {
        // Friday's ring skipped: next is Monday.
        val now = at(london, 2025, 3, 7, 5, 0)
        val a = alarm(6, 30, Days.WEEKDAYS)
        a.skip = Next.occurrence(a, now, london)!!
        assertEquals(at(london, 2025, 3, 10, 6, 30), Next.ring(a, now, london))
        assertEquals(at(london, 2025, 3, 10, 6, 30), Next.afterSkip(a, now, london))
    }

    @Test fun snoozeComesFirst() {
        val now = at(london, 2025, 3, 3, 6, 31)
        val a = alarm(6, 30, Days.WEEKDAYS).apply { snoozedTo = at(london, 2025, 3, 3, 6, 40) }
        assertEquals(at(london, 2025, 3, 3, 6, 40), Next.ring(a, now, london))
        // After the snooze, back to the days.
        assertEquals(at(london, 2025, 3, 4, 6, 30), Next.ring(a, at(london, 2025, 3, 3, 6, 41), london))
    }

    @Test fun springForwardGapRingsWhenTheClocksLand() {
        // UK clocks go from 1:00 to 2:00 on 30 March 2025: 1:30 doesn't exist, it rings at 2:30 BST.
        val now = at(london, 2025, 3, 29, 23, 0)
        val t = Next.ring(alarm(1, 30), now, london)!!
        assertEquals(LocalDateTime.of(2025, 3, 30, 2, 30), local(t, london))
        // An hour after midnight GMT plus 30 minutes, in real time: 1 h 30 min after 0:00.
        assertEquals(at(london, 2025, 3, 30, 0, 0) + 90 * 60_000L, t)
    }

    @Test fun springForwardInNewYork() {
        // 9 March 2025, 2:00 → 3:00 in New York: a 2:15 alarm rings at 3:15.
        val now = at(ny, 2025, 3, 9, 0, 30)
        val t = Next.ring(alarm(2, 15, Days.EVERY), now, ny)!!
        assertEquals(LocalDateTime.of(2025, 3, 9, 3, 15), local(t, ny))
        // And the day after, at 2:15 again.
        assertEquals(LocalDateTime.of(2025, 3, 10, 2, 15), local(Next.ring(alarm(2, 15, Days.EVERY), t, ny)!!, ny))
    }

    @Test fun fallBackRingsOnceTheFirstTime() {
        // UK clocks go from 2:00 back to 1:00 on 26 October 2025: 1:30 happens twice; it rings the first (BST).
        val now = at(london, 2025, 10, 26, 0, 0)
        val a = alarm(1, 30, Days.EVERY)
        val t = Next.ring(a, now, london)!!
        val first = ZonedDateTime.ofLocal(LocalDateTime.of(2025, 10, 26, 1, 30), london, java.time.ZoneOffset.ofHours(1)).toInstant().toEpochMilli()
        assertEquals(first, t)
        // Not again an hour later at the second 1:30: next is tomorrow.
        val next = Next.ring(a, t, london)!!
        assertEquals(LocalDateTime.of(2025, 10, 27, 1, 30), local(next, london))
    }

    @Test fun fallBackDayIsTwentyFiveHoursLong() {
        // A 7:00 alarm across the change is still at 7:00 on the clock.
        val now = at(london, 2025, 10, 25, 8, 0)
        val t = Next.ring(alarm(7, 0, Days.EVERY), now, london)!!
        assertEquals(LocalDateTime.of(2025, 10, 26, 7, 0), local(t, london))
        assertEquals(24 * 3600_000L, t - at(london, 2025, 10, 25, 7, 0) - 3600_000L)
    }

    @Test fun newTimeZoneKeepsTheClockTime() {
        // A 7:00 alarm, worked out again after flying to Tokyo, rings at 7:00 Tokyo time.
        val now = at(london, 2025, 6, 2, 12, 0)    // 20:00 in Tokyo
        val t = Next.ring(alarm(7, 0, Days.EVERY), now, tokyo)!!
        assertEquals(LocalDateTime.of(2025, 6, 3, 7, 0), local(t, tokyo))
        val home = Next.ring(alarm(7, 0, Days.EVERY), now, london)!!
        assertEquals(LocalDateTime.of(2025, 6, 3, 7, 0), local(home, london))
        assertTrue(home != t)
    }

    @Test fun acrossMonthEnds() {
        // 31 January late at night: a once at 6:00 rings on 1 February.
        assertEquals(LocalDateTime.of(2025, 2, 1, 6, 0), local(Next.ring(alarm(6, 0), at(london, 2025, 1, 31, 23, 0), london)!!, london))
        // 28 February in a common year: next is 1 March.
        assertEquals(LocalDateTime.of(2025, 3, 1, 6, 0), local(Next.ring(alarm(6, 0), at(london, 2025, 2, 28, 22, 0), london)!!, london))
        // In a leap year: 29 February.
        assertEquals(LocalDateTime.of(2024, 2, 29, 6, 0), local(Next.ring(alarm(6, 0), at(london, 2024, 2, 28, 22, 0), london)!!, london))
        // 30 April: next is 1 May.
        assertEquals(LocalDateTime.of(2025, 5, 1, 6, 0), local(Next.ring(alarm(6, 0), at(london, 2025, 4, 30, 22, 0), london)!!, london))
        // New Year's Eve: next is 1 January.
        assertEquals(LocalDateTime.of(2026, 1, 1, 6, 0), local(Next.ring(alarm(6, 0), at(london, 2025, 12, 31, 22, 0), london)!!, london))
        // Weekdays across a month end: Friday 31 January 2025, after the ring, is Monday 3 February.
        assertEquals(LocalDateTime.of(2025, 2, 3, 6, 0), local(Next.ring(alarm(6, 0, Days.WEEKDAYS), at(london, 2025, 1, 31, 7, 0), london)!!, london))
    }

    @Test fun soonestPicksTheNext() {
        val now = at(london, 2025, 3, 3, 5, 0)
        val a = Alarm(1L, 6, 30, Days.WEEKDAYS)
        val b = Alarm(2L, 5, 45, 0)
        val c = Alarm(3L, 5, 30, 0, on = false)
        val s = Next.soonest(listOf(a, b, c), now, london)!!
        assertEquals(2L, s.first.id)
        assertEquals(at(london, 2025, 3, 3, 5, 45), s.second)
    }

    @Test fun betweenGivesADaysRings() {
        val now = at(london, 2025, 3, 3, 23, 0)
        val a = Alarm(1L, 6, 30, Days.EVERY)
        val b = Alarm(2L, 13, 0, 0)
        val rings = Next.between(listOf(a, b), now, now + 24 * 3600_000L, london)
        assertEquals(listOf(at(london, 2025, 3, 4, 6, 30), at(london, 2025, 3, 4, 13, 0)), rings.map { it.second })
        // A snoozed alarm shows the snooze, then its usual ring.
        a.snoozedTo = at(london, 2025, 3, 3, 23, 10)
        val again = Next.between(listOf(a), now, now + 24 * 3600_000L, london)
        assertEquals(listOf(at(london, 2025, 3, 3, 23, 10), at(london, 2025, 3, 4, 6, 30)), again.map { it.second })
    }
}
