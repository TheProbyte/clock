package com.theprobyte.clock

import android.content.Context
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/** Times, lengths and days in words, the way Chime says them. The pure parts are tested on the computer. */
object Words {
    /** Lower case, no accents, single spaces: for matching what's typed. */
    fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()

    /** How long until something: "7 h 20 min", "45 min", "1 min", "under a minute", "2 days". */
    fun until(ms: Long): String {
        if (ms < 60_000L) return "under a minute"
        val mins = (ms + 59_999L) / 60_000L
        val h = mins / 60
        val m = mins % 60
        if (h >= 48) { val days = (h + 12) / 24; return "$days days" }
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "$h h $m min"
        }
    }

    /** A time of day: "6:30" and "18:05" in 24-hour, "6:30" and "6:05" in 12-hour ([suffix] adds " AM"/" PM"). */
    fun hm(hour: Int, minute: Int, h24: Boolean, suffix: Boolean = !h24): String {
        if (h24) return "$hour:${minute.toString().padStart(2, '0')}"
        val h = if (hour % 12 == 0) 12 else hour % 12
        return "$h:${minute.toString().padStart(2, '0')}" + if (suffix) (if (hour < 12) " AM" else " PM") else ""
    }

    /** "AM" or "PM", for a small label beside a big 12-hour time. */
    fun ampm(hour: Int) = if (hour < 12) "AM" else "PM"

    /** A countdown or stopwatch: "4:12", "1:02:03"; with [tenths], "12:48.3". */
    fun span(ms: Long, tenths: Boolean = false): String {
        val t = ms.coerceAtLeast(0L)
        val total = if (tenths) t / 1000 else (t + 999) / 1000
        val h = total / 3600
        val m = (total / 60) % 60
        val s = total % 60
        val base = if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
        return if (tenths) base + "." + ((t / 100) % 10) else base
    }

    /** A timer's length in words: "5 min", "1 h 30 min", "45 s", "2 min 30 s". */
    fun length(sec: Int): String {
        val h = sec / 3600
        val m = (sec / 60) % 60
        val s = sec % 60
        val parts = ArrayList<String>()
        if (h > 0) parts.add("$h h")
        if (m > 0) parts.add("$m min")
        if (s > 0) parts.add("$s s")
        return if (parts.isEmpty()) "0 s" else parts.joinToString(" ")
    }

    // ---- On the phone ----

    /** 24-hour time, as Settings says or as the phone has it. */
    fun h24(ctx: Context): Boolean = when (ChimeApp.prefs(ctx).hours) {
        1 -> false
        2 -> true
        else -> android.text.format.DateFormat.is24HourFormat(ctx)
    }

    fun clock(ctx: Context, ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        return hm(t.hour, t.minute, h24(ctx))
    }

    /** The first day of the week (1 = Monday … 7 = Sunday), as Settings says or as the phone's language has it. */
    fun weekStart(ctx: Context): Int {
        val p = ChimeApp.prefs(ctx).weekStart
        return if (p in 1..7) p else WeekFields.of(Locale.getDefault()).firstDayOfWeek.value
    }

    fun dayName(n: Int): String = Days.long(DayOfWeek.of(n.coerceIn(1, 7)))

    /** When a ring is, from now: "today", "tomorrow", or the day's name within the week, else the date. */
    fun day(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (val gap = java.time.temporal.ChronoUnit.DAYS.between(today, d)) {
            0L -> "today"
            1L -> "tomorrow"
            in 2L..6L -> Days.long(d.dayOfWeek)
            else -> "${d.dayOfMonth} " + d.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()) + if (gap > 300) " ${d.year}" else ""
        }
    }
}

/** Settings › Help › Gestures: what's done by holding, swiping or dragging, which nothing on the screen shows. Add new ones here. */
object Help {
    val GESTURES = listOf(
        "Hold an alarm" to "When it rings next and how it rings; skip the next one, turn it off, or delete it",
        "Tap the next 24 hours" to "Sunrise, sunset, daylight and what rings; a new alarm, or skip the next",
        "Pull a page down" to "It stays lower, the top in reach. Push it up, or Back, to put it back",
        "Swipe home left or right" to "Alarms, weather, stopwatch, timers and the world clock, in that order. The next one follows your finger: let go past a third of the way, or flick",
        "Slide across the days" to "In an alarm, put a finger on a day and slide: every day passed turns the same way",
        "Turn the dial" to "The outer ring sets the hour, the inner one the minutes. Flick it to spin",
        "Tap Snooze in an alarm" to "Each tap the next length; hold it to see them all",
        "Slide Stop" to "On the ringing screen Stop is a slide, so a pocket can't stop an alarm",
        "Tap a length under the timer dial" to "5, 10, 15 or 20 minutes, started on the dial",
        "Turn the timer dial" to "Once round is an hour. Flick it to spin, tap its middle to start, hold its middle to type a time. Across it, away from the knob, swipes to the next room",
        "Tap the timer on the dial" to "Pauses it or goes on; a done one stops, and goes",
        "Swipe the timer on the dial up" to "It goes up into a bar over the dial, and the dial is free for the next one. Starting another sends it up too",
        "Tap a timer's bar" to "Pauses it or goes on. +1 at its end while it runs, a cross while it waits",
        "Hold a timer" to "What it is and when it ends; rename, reset or delete it",
        "Tap the stopwatch" to "Starts it and pauses it. Lap and Reset fade in beside it",
        "Hold the stopwatch" to "Its laps: fastest, slowest and the average; copy the times",
        "Swipe the weather up" to "A sun rises from the bottom; let go once it glows to ask again",
        "Tap the weather" to "Now: feels like, wind, damp, today's rain and light, and Your city. Tap an hour or a day for its own",
        "Tap a city" to "Its date, sunrise and sunset; move it up or down, or take it away",
    )
}
