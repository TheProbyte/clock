package com.theprobyte.clock

import android.content.Context
import android.os.SystemClock
import java.time.ZoneId

/** What can be done to alarms, from home, the notifications and other apps. Each change books again ([Store]). */
object Alarms {
    /** A new alarm at [hour]:[minute], on, from Settings' defaults. */
    fun make(ctx: Context, hour: Int, minute: Int, days: Int = 0, name: String = ""): Alarm =
        Alarm(Store.newId(ctx), hour, minute, days, name)

    fun turn(ctx: Context, id: Long, on: Boolean) = Store.edit(ctx, if (on) "on" else "off") { l ->
        l.firstOrNull { it.id == id }?.let { a -> a.on = on; a.snoozedTo = 0L; if (!on) a.skip = 0L }
    }

    /** Skips the next ring only (a repeating alarm); a one-off alarm is simply turned off. */
    fun skipNext(ctx: Context, id: Long) {
        val now = System.currentTimeMillis()
        Store.edit(ctx, "skip") { l ->
            val a = l.firstOrNull { it.id == id } ?: return@edit
            if (!a.repeats) { a.on = false; return@edit }
            a.snoozedTo = 0L
            a.skip = Next.occurrence(a, now, ZoneId.systemDefault()) ?: 0L
        }
    }

    fun unskip(ctx: Context, id: Long) = Store.edit(ctx, "unskip") { l -> l.firstOrNull { it.id == id }?.skip = 0L }

    /** The 2-hour notice's Dismiss early: that one ring won't happen (a snooze is let go too). */
    fun dismissEarly(ctx: Context, id: Long, at: Long) {
        Store.edit(ctx, "dismiss early") { l ->
            val a = l.firstOrNull { it.id == id } ?: return@edit
            if (a.snoozedTo > 0L && a.snoozedTo == at) { a.snoozedTo = 0L; if (!a.repeats) a.on = false; return@edit }
            if (!a.repeats) a.on = false else a.skip = at
        }
        Notify.cancelSoon(ctx)
    }

    /** Is [a]'s next ring the skipped one (so its card says "skipping Tue")? */
    fun skipping(a: Alarm, now: Long) = a.on && a.skip > now

    /** How an alarm's next ring reads on its card: "in 7 h 20 min", "skipping Tue", "snoozed to 6:40", "off". */
    fun state(ctx: Context, a: Alarm, now: Long = System.currentTimeMillis()): String {
        if (!a.on) return "Off"
        if (a.snoozedTo > now) return "Snoozed to ${Words.clock(ctx, a.snoozedTo)}"
        val next = Next.ring(a, now, ZoneId.systemDefault()) ?: return "Off"
        if (skipping(a, now)) return "Skipping " + Days.short(java.time.Instant.ofEpochMilli(a.skip).atZone(ZoneId.systemDefault()).dayOfWeek)
        return "In " + Words.until(next - now)
    }
}

/** What can be done to timers. Times run on the phone's time since it started, so a changed clock can't move them. */
object Timers {
    fun now() = SystemClock.elapsedRealtime()
    fun wall() = System.currentTimeMillis()

    /**
     * The timer on the timers room's big dial (0: none; the dial is free to set a new one). Every other timer
     * is a bar above it. Memory only: after a restart they're all bars.
     */
    @Volatile var onDial = 0L

    /** A new timer for [seconds], started at once; it joins the presets. [dial]: it runs on the big dial. */
    fun start(ctx: Context, seconds: Int, label: String = "", dial: Boolean = false): Timer {
        val t = Timer(Store.newId(ctx), label, seconds * 1000L)
        t.start(now(), wall())
        if (dial) onDial = t.id
        Store.editTimers(ctx, "timer") { it.add(t) }
        ChimeApp.prefs(ctx).used(seconds)
        return t
    }

    fun toggle(ctx: Context, id: Long) = Store.editTimers(ctx, "timer toggle") { l ->
        l.firstOrNull { it.id == id }?.let { t -> if (t.running) t.pause(now()) else t.start(now(), wall()) }
    }

    fun addMinute(ctx: Context, id: Long) {
        if (Ringing.timers.any { it.timerId == id }) { RingService.send(ctx, RingService.SNOOZE); return }
        Store.editTimers(ctx, "timer +1") { l -> l.firstOrNull { it.id == id }?.addMinute(now(), wall()) }
    }

    fun reset(ctx: Context, id: Long) {
        if (Ringing.timers.any { it.timerId == id }) { RingService.send(ctx, RingService.STOP); return }
        // One that's done (its ringing already over) goes, as every timer does once it has rung.
        if (Store.timer(ctx, id)?.ringing == true) { remove(ctx, id); return }
        Store.editTimers(ctx, "timer reset") { l -> l.firstOrNull { it.id == id }?.reset() }
    }

    fun remove(ctx: Context, id: Long): Timer? {
        var gone: Timer? = null
        Store.editTimers(ctx, "timer removed") { l -> val i = l.indexOfFirst { it.id == id }; if (i >= 0) gone = l.removeAt(i) }
        return gone
    }

    fun rename(ctx: Context, id: Long, label: String) = Store.editTimers(ctx, "timer renamed") { l -> l.firstOrNull { it.id == id }?.label = label }

    /** What the ringing screen says: "Pasta is done", "Pasta and Eggs are done", "Your timer is done". */
    fun doneWords(labels: List<String>): String {
        val named = labels.map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            named.isEmpty() -> if (labels.size > 1) "${labels.size} timers are done" else "Your timer is done"
            named.size == 1 && labels.size == 1 -> "${named[0]} is done"
            else -> {
                val all = named + List(labels.size - named.size) { "a timer" }
                all.dropLast(1).joinToString(", ") + " and " + all.last() + " are done"
            }
        }
    }
}
