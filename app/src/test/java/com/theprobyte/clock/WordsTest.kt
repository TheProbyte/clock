package com.theprobyte.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How times read: "in 7 h 20 min", "6:30 AM", "4:12", "12:48.3"; timers done; the rising volume and made sounds. */
class WordsTest {
    @Test fun untilWords() {
        assertEquals("under a minute", Words.until(30_000L))
        assertEquals("1 min", Words.until(60_000L))
        assertEquals("2 min", Words.until(61_000L))
        assertEquals("45 min", Words.until(45 * 60_000L))
        assertEquals("1 h", Words.until(60 * 60_000L))
        assertEquals("7 h 20 min", Words.until((7 * 60 + 20) * 60_000L))
        assertEquals("47 h 59 min", Words.until((47 * 60 + 59) * 60_000L))
        assertEquals("3 days", Words.until(3 * 24 * 3600_000L))
    }

    @Test fun clockTimes() {
        assertEquals("6:30", Words.hm(6, 30, true))
        assertEquals("18:05", Words.hm(18, 5, true))
        assertEquals("6:30 AM", Words.hm(6, 30, false))
        assertEquals("12:00 PM", Words.hm(12, 0, false))
        assertEquals("12:15 AM", Words.hm(0, 15, false))
        assertEquals("6:05", Words.hm(18, 5, false, suffix = false))
    }

    @Test fun spans() {
        assertEquals("0:00", Words.span(0L))
        assertEquals("4:12", Words.span(252_000L))
        assertEquals("4:12", Words.span(251_001L))   // a countdown shows the second it's in
        assertEquals("1:02:03", Words.span(3_723_000L))
        assertEquals("12:48.3", Words.span(768_345L, tenths = true))
    }

    @Test fun lengths() {
        assertEquals("5 min", Words.length(300))
        assertEquals("1 h 30 min", Words.length(5400))
        assertEquals("2 min 30 s", Words.length(150))
        assertEquals("45 s", Words.length(45))
    }

    @Test fun timersDone() {
        assertEquals("Your timer is done", Timers.doneWords(listOf("")))
        assertEquals("Pasta is done", Timers.doneWords(listOf("Pasta")))
        assertEquals("Pasta and Eggs are done", Timers.doneWords(listOf("Pasta", "Eggs")))
        assertEquals("Pasta and a timer are done", Timers.doneWords(listOf("Pasta", "")))
        assertEquals("2 timers are done", Timers.doneWords(listOf("", "")))
    }

    @Test fun foldIgnoresAccentsAndCase() {
        assertEquals("cafe au lait", Words.fold("Café-au  LAIT"))
    }

    @Test fun riseIsGentleThenFull() {
        assertEquals(1f, Sounds.riseVolume(0f, 0), 0f)
        assertEquals(0.01f, Sounds.riseVolume(0f, 30), 0.0001f)
        assertEquals(0.1f, Sounds.riseVolume(15f, 30), 0.001f)
        assertEquals(1f, Sounds.riseVolume(30f, 30), 0.0001f)
        assertEquals(1f, Sounds.riseVolume(90f, 30), 0.0001f)
        var last = 0f
        for (i in 0..30) { val v = Sounds.riseVolume(i.toFloat(), 30); assertTrue(v >= last); last = v }
    }

    @Test fun madeSoundsAreWholeAndNeverClip() {
        for (m in Sounds.MADE) {
            val pcm = Sounds.pcm(m.key)
            assertEquals(Sounds.RATE * 3, pcm.size)
            assertTrue("${m.key} is silent", pcm.any { kotlin.math.abs(it.toInt()) > 2000 })
            assertTrue("${m.key} clips", pcm.all { it != Short.MAX_VALUE && it != Short.MIN_VALUE })
        }
    }
}
