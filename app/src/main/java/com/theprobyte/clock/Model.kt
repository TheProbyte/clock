package com.theprobyte.clock

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * An alarm: a time of day, the days it repeats on (none: once), and how it rings. Plain Kotlin, so
 * the next-time maths can be tested on the computer ([Next]).
 */
class Alarm(
    var id: Long,
    var hour: Int,
    var minute: Int,
    /** Bit 0 is Monday … bit 6 Sunday. 0: rings once, the next time the clock shows its time. */
    var days: Int = 0,
    var name: String = "",
    var on: Boolean = true,
    /** "" = the phone's alarm sound; "made:<key>" = one of Chime's own ([Sounds]); else a sound's address on the phone. */
    var sound: String = "",
    /** The sound's name as the picker gave it, for the editor ("Cesium"). */
    var soundName: String = "",
    /** Minutes Snooze gives; 0 = Settings' snooze. */
    var snooze: Int = 0,
    /** Starts quiet and rises (over Settings' rise time). */
    var gentle: Boolean = true,
    var vibrate: Boolean = true,
    /** The one ring (its time, ms) that won't happen ("Skip the next one"); 0 for none. */
    var skip: Long = 0L,
    /** Snoozed: when it rings again (ms); 0 when not snoozed. */
    var snoozedTo: Long = 0L,
) {
    val repeats get() = days != 0

    fun copy(): Alarm = fromJson(toJson())

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("h", hour).put("m", minute).put("days", days).put("name", name).put("on", on)
        .put("sound", sound).put("soundName", soundName).put("snooze", snooze).put("gentle", gentle)
        .put("vibrate", vibrate).put("skip", skip).put("snoozedTo", snoozedTo)

    companion object {
        fun fromJson(o: JSONObject) = Alarm(
            o.getLong("id"), o.optInt("h", 7).coerceIn(0, 23), o.optInt("m", 0).coerceIn(0, 59), o.optInt("days", 0) and 0x7F,
            o.optString("name", ""), o.optBoolean("on", true), o.optString("sound", ""), o.optString("soundName", ""),
            o.optInt("snooze", 0), o.optBoolean("gentle", true), o.optBoolean("vibrate", true),
            o.optLong("skip", 0L), o.optLong("snoozedTo", 0L),
        )

        fun listToJson(list: List<Alarm>): String = JSONArray().apply { for (a in list) put(a.toJson()) }.toString()

        /** Every alarm that can be read; one that can't is left out rather than losing the rest. */
        fun listFromJson(s: String): List<Alarm> {
            val arr = try { JSONArray(s) } catch (e: Exception) { return emptyList() }
            val out = ArrayList<Alarm>()
            for (i in 0 until arr.length()) try { out.add(fromJson(arr.getJSONObject(i))) } catch (e: Exception) { }
            return out
        }
    }
}

/** Days of the week as bits: Monday is bit 0, Sunday bit 6. */
object Days {
    const val WEEKDAYS = 0b0011111
    const val WEEKEND = 0b1100000
    const val EVERY = 0b1111111

    fun bit(d: DayOfWeek) = 1 shl (d.value - 1)
    fun has(days: Int, d: DayOfWeek) = days and bit(d) != 0

    /** The days in the order a week is shown, from [start] (1 = Monday … 7 = Sunday). */
    fun order(start: Int): List<DayOfWeek> = (0 until 7).map { DayOfWeek.of(((start - 1 + it) % 7) + 1) }

    /**
     * How the days read: "Every day", "Weekdays", "Weekends", "Mon, Wed and Fri", "Sat and Sun"; 3 or more
     * days in a row as one stretch, "Mon–Thu", "Mon–Wed and Fri", "Fri–Mon" (round the week's end); in the
     * order the week is shown ([start]). Empty for once.
     */
    fun words(days: Int, start: Int = 1): String = when (days and EVERY) {
        0 -> ""
        EVERY -> "Every day"
        WEEKDAYS -> "Weekdays"
        WEEKEND -> "Weekends"
        else -> {
            var week = order(start)
            if (week.count { has(days, it) } == 1) "Every " + long(week.first { has(days, it) })
            else {
                // A stretch going round the week's end is read from where it starts.
                if (has(days, week.first()) && has(days, week.last())) {
                    val gap = week.indexOfLast { !has(days, it) }
                    week = week.drop(gap + 1) + week.take(gap + 1)
                }
                val parts = ArrayList<String>()
                var i = 0
                while (i < 7) {
                    if (!has(days, week[i])) { i++; continue }
                    var j = i
                    while (j + 1 < 7 && has(days, week[j + 1])) j++
                    if (j - i >= 2) parts.add(short(week[i]) + "–" + short(week[j]))
                    else for (k in i..j) parts.add(short(week[k]))
                    i = j + 1
                }
                if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
            }
        }
    }

    fun short(d: DayOfWeek) = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[d.value - 1]
    fun long(d: DayOfWeek) = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")[d.value - 1]
    fun letter(d: DayOfWeek) = "MTWTFSS"[d.value - 1].toString()
}

/**
 * When an alarm rings next. Wall-clock times in the phone's time zone, worked out afresh each time it's
 * booked, so a new time zone keeps 7:00 at 7:00 where you are.
 * - A time that doesn't exist (the clocks go forward over it) rings when the clocks land: 2:30 in a gap
 *   from 2:00 to 3:00 rings at 3:30, the same time after the change as it would have been.
 * - A time that happens twice (the clocks go back) rings once, the first time.
 * - Skipping passes over exactly one ring; snoozing rings at the snoozed time first.
 */
object Next {
    /** The next ring of [a] after [now] (ms) in [zone], or null when it's off. */
    fun ring(a: Alarm, now: Long, zone: ZoneId): Long? {
        if (!a.on) return null
        if (a.snoozedTo > now) return a.snoozedTo
        val t = occurrence(a, now, zone) ?: return null
        if (t == a.skip) return occurrence(a, t, zone)
        return t
    }

    /** The first time after [after] that the clock shows [a]'s time on one of its days (any day, for once). */
    fun occurrence(a: Alarm, after: Long, zone: ZoneId): Long? {
        val start = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        // Yesterday too: a time just after a gap can land a ring of yesterday's date later than [after].
        for (i in -1..8) {
            val day = start.plusDays(i.toLong())
            if (a.days != 0 && !Days.has(a.days, day.dayOfWeek)) continue
            val ms = ZonedDateTime.ofLocal(LocalDateTime.of(day, LocalTime.of(a.hour, a.minute)), zone, null).toInstant().toEpochMilli()
            if (ms > after) return ms
        }
        return null
    }

    /** The ring after the next one (what "Skip the next one" leads to), for saying so. */
    fun afterSkip(a: Alarm, now: Long, zone: ZoneId): Long? {
        val n = occurrence(a, now, zone) ?: return null
        return occurrence(a, n, zone)
    }

    /** The soonest of [alarms] after [now], with when. */
    fun soonest(alarms: List<Alarm>, now: Long, zone: ZoneId): Pair<Alarm, Long>? =
        alarms.mapNotNull { a -> ring(a, now, zone)?.let { a to it } }.minByOrNull { it.second }

    /** Rings between [from] (exclusive) and [to] (inclusive), for the band of the next 24 hours: each alarm's rings, in order. */
    fun between(alarms: List<Alarm>, from: Long, to: Long, zone: ZoneId): List<Pair<Alarm, Long>> {
        val out = ArrayList<Pair<Alarm, Long>>()
        for (a in alarms) {
            var t = ring(a, from, zone)
            // After a snoozed ring, the alarm carries on as if it weren't snoozed.
            val plain = Alarm(a.id, a.hour, a.minute, a.days, on = a.on, skip = a.skip)
            var guard = 0
            while (t != null && t <= to && guard++ < 4) {
                out.add(a to t)
                if (!a.repeats) break
                t = ring(plain, t, zone)
            }
        }
        return out.sortedBy { it.second }
    }
}

/** A countdown: it runs (ending at [endsAt]), is paused (with [left] to go), or has rung and waits to be stopped. */
class Timer(
    var id: Long,
    var label: String,
    /** How long it was set for, ms (+1 min adds to it). */
    var total: Long,
    /** While running: when it ends, as the phone's time since it started (elapsedRealtime) … */
    var endsAt: Long = 0L,
    /** … and as the wall clock, so a restart can find it again. */
    var endsWall: Long = 0L,
    /** While paused: ms to go. */
    var left: Long = total,
    var running: Boolean = false,
    var ringing: Boolean = false,
) {
    /** Ms to go at [elapsed] (elapsedRealtime); below 0 once it's over. */
    fun remaining(elapsed: Long): Long = if (running) endsAt - elapsed else left

    fun start(elapsed: Long, wall: Long) { if (running) return; endsAt = elapsed + left; endsWall = wall + left; running = true; ringing = false }
    fun pause(elapsed: Long) { if (!running) return; left = (endsAt - elapsed).coerceAtLeast(0L); running = false }
    fun reset() { running = false; ringing = false; left = total; endsAt = 0L; endsWall = 0L }

    /** +1 min: to the time left (or, once rung, a new minute from now). Its length stays, for Reset. */
    fun addMinute(elapsed: Long, wall: Long) {
        if (ringing || (running && endsAt <= elapsed)) { ringing = false; running = false; left = 60_000L; start(elapsed, wall); return }
        if (running) { endsAt += 60_000L; endsWall += 60_000L } else left += 60_000L
    }

    /** After a restart the phone's time-since-start begins again: what's left comes from the wall clock. */
    fun afterRestart(elapsed: Long, wall: Long) { if (running) endsAt = elapsed + (endsWall - wall) }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("label", label).put("total", total).put("endsAt", endsAt)
        .put("endsWall", endsWall).put("left", left).put("running", running).put("ringing", ringing)

    companion object {
        fun fromJson(o: JSONObject) = Timer(o.getLong("id"), o.optString("label", ""), o.optLong("total", 60_000L),
            o.optLong("endsAt", 0L), o.optLong("endsWall", 0L), o.optLong("left", 0L), o.optBoolean("running", false), o.optBoolean("ringing", false))
    }
}

/**
 * The stopwatch: running from [startedAt] (elapsedRealtime) on top of [before], and its laps (the total at each).
 * [startedWall] is the same moment on the wall clock, to carry it on after a restart.
 */
class Stopwatch(
    var running: Boolean = false,
    var startedAt: Long = 0L,
    var before: Long = 0L,
    val laps: MutableList<Long> = ArrayList(),
    var startedWall: Long = 0L,
) {
    fun total(elapsed: Long): Long = before + if (running) elapsed - startedAt else 0L
    fun start(elapsed: Long, wall: Long = System.currentTimeMillis()) { if (running) return; startedAt = elapsed; startedWall = wall; running = true }

    /** After a restart the phone's time-since-start begins again: where it started comes from the wall clock. */
    fun afterRestart(elapsed: Long, wall: Long) { if (running && startedWall > 0L) startedAt = elapsed - (wall - startedWall).coerceAtLeast(0L) }
    fun pause(elapsed: Long) { if (!running) return; before += elapsed - startedAt; running = false }
    fun reset() { running = false; before = 0L; startedAt = 0L; laps.clear() }
    fun lap(elapsed: Long) { if (total(elapsed) > 0L) laps.add(total(elapsed)) }

    /** Each lap's own length, first lap first. */
    fun splits(): List<Long> = laps.mapIndexed { i, t -> t - (if (i == 0) 0L else laps[i - 1]) }

    /** The fastest and slowest laps (their indexes), once there are 3 or more to tell apart. */
    fun extremes(): Pair<Int, Int>? {
        val s = splits()
        if (s.size < 3) return null
        val fast = s.indices.minByOrNull { s[it] }!!
        val slow = s.indices.maxByOrNull { s[it] }!!
        return if (s[fast] == s[slow]) null else fast to slow
    }

    fun toJson(): JSONObject = JSONObject().put("running", running).put("startedAt", startedAt).put("before", before)
        .put("startedWall", startedWall).put("laps", JSONArray().apply { for (l in laps) put(l) })

    companion object {
        fun fromJson(o: JSONObject): Stopwatch {
            val s = Stopwatch(o.optBoolean("running"), o.optLong("startedAt"), o.optLong("before"), startedWall = o.optLong("startedWall"))
            o.optJSONArray("laps")?.let { for (i in 0 until it.length()) s.laps.add(it.getLong(i)) }
            return s
        }
    }
}
