package com.theprobyte.clock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.widget.Toast
import java.time.ZoneId

/**
 * Being the phone's clock app: Android's AlarmClock intents (SET_ALARM, SET_TIMER, SHOW_ALARMS,
 * SHOW_TIMERS, DISMISS_ALARM, SNOOZE_ALARM, DISMISS_TIMER), as Notes' timer answers, Bloom and the
 * Assistant send them. Asked to skip the screen, it's done quietly with a short word; otherwise Chime
 * opens where it should (the alarm's editor, the timers).
 */
object Intents {
    // Chime's own ways in (from its notifications and the alarm clock's icon in the status bar).
    const val SHOW_ALARMS_INSIDE = "com.theprobyte.clock.SHOW_ALARMS"
    const val SHOW_TIMERS_INSIDE = "com.theprobyte.clock.SHOW_TIMERS"
    const val SHOW_STOPWATCH_INSIDE = "com.theprobyte.clock.SHOW_STOPWATCH"
    const val SHOW_WORLD_INSIDE = "com.theprobyte.clock.SHOW_WORLD"
    /** The weather, asked again as it opens (Pane's weather opens it; anyone may: it shows and asks, nothing more). */
    const val SHOW_WEATHER_INSIDE = "com.theprobyte.clock.SHOW_WEATHER"
    const val NEW_ALARM_INSIDE = "com.theprobyte.clock.NEW_ALARM"
    const val NEW_TIMER_INSIDE = "com.theprobyte.clock.NEW_TIMER"

    /** Opens what an intent asks for inside Chime (a room, a new alarm or timer). */
    fun take(a: MainActivity, i: Intent) {
        val room = when (i.action) {
            SHOW_ALARMS_INSIDE, AlarmClock.ACTION_SHOW_ALARMS, NEW_ALARM_INSIDE -> 0
            SHOW_TIMERS_INSIDE, AlarmClock.ACTION_SHOW_TIMERS, NEW_TIMER_INSIDE -> 3
            SHOW_STOPWATCH_INSIDE -> 2
            SHOW_WORLD_INSIDE -> 4
            SHOW_WEATHER_INSIDE -> 1
            else -> return
        }
        a.popTo { it is HomeScreen }
        val home = a.home() ?: return
        home.go(room, animate = false)
        if (i.action == NEW_ALARM_INSIDE) a.push(EditorScreen(a, null))
        if (i.action == NEW_TIMER_INSIDE) home.roomAs<TimersRoom>()?.create(home)
        // Once the room is up on the screen, the sun rises and it asks again.
        if (i.action == SHOW_WEATHER_INSIDE) home.postDelayed({ home.askAgain() }, 450L)
    }

    /** Calendar's days (Sunday = 1 … Saturday = 7) as Chime's bits (Monday = bit 0). */
    fun daysFrom(calendarDays: List<Int>?): Int {
        var bits = 0
        for (c in calendarDays ?: emptyList()) if (c in 1..7) bits = bits or (1 shl ((c + 5) % 7))
        return bits
    }

    /** What happens to an intent from another app. Returns what to open in Chime (one of the INSIDE actions), or null for nothing. */
    fun handle(ctx: Context, i: Intent, say: (String) -> Unit): Intent? {
        val quiet = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val msg = i.getStringExtra(AlarmClock.EXTRA_MESSAGE)?.trim().orEmpty()
        when (i.action) {
            AlarmClock.ACTION_SET_ALARM -> {
                if (!i.hasExtra(AlarmClock.EXTRA_HOUR)) return Intent(NEW_ALARM_INSIDE)
                val h = i.getIntExtra(AlarmClock.EXTRA_HOUR, 7).coerceIn(0, 23)
                val m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).coerceIn(0, 59)
                val days = daysFrom(i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS))
                // The same alarm already there is turned on rather than made twice.
                val same = Store.alarms(ctx).firstOrNull { it.hour == h && it.minute == m && it.days == days && (msg.isEmpty() || it.name == msg) }
                val a = same?.apply { on = true; skip = 0L } ?: Alarms.make(ctx, h, m, days, msg)
                i.getStringExtra(AlarmClock.EXTRA_RINGTONE)?.let { r ->
                    if (r != AlarmClock.VALUE_RINGTONE_SILENT && r.isNotEmpty()) { a.sound = r; a.soundName = "" }
                }
                if (i.hasExtra(AlarmClock.EXTRA_VIBRATE)) a.vibrate = i.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true)
                Store.put(ctx, a, "asked")
                val at = Next.ring(a, System.currentTimeMillis(), ZoneId.systemDefault())
                say("Alarm set for ${Words.hm(h, m, Words.h24(ctx))}" + (at?.let { ", in " + Words.until(it - System.currentTimeMillis()) } ?: ""))
                return if (quiet) null else Intent(SHOW_ALARMS_INSIDE)
            }
            AlarmClock.ACTION_SET_TIMER -> {
                val sec = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
                if (sec !in 1..86_400) return Intent(NEW_TIMER_INSIDE)
                Timers.start(ctx, sec, msg)
                say("Timer started: " + Words.length(sec))
                return if (quiet) null else Intent(SHOW_TIMERS_INSIDE)
            }
            AlarmClock.ACTION_SHOW_ALARMS -> return Intent(SHOW_ALARMS_INSIDE)
            AlarmClock.ACTION_SHOW_TIMERS -> return Intent(SHOW_TIMERS_INSIDE)
            AlarmClock.ACTION_DISMISS_ALARM -> { dismiss(ctx, i, say); return null }
            AlarmClock.ACTION_SNOOZE_ALARM -> {
                if (Ringing.alarm == null) { say("No alarm is ringing"); return null }
                val mins = i.getIntExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, 0)
                ctx.startService(Intent(ctx, RingService::class.java).setAction(RingService.SNOOZE).putExtra("minutes", mins))
                return null
            }
            AlarmClock.ACTION_DISMISS_TIMER -> {
                if (Ringing.timers.isEmpty()) say("No timer is ringing") else RingService.send(ctx, RingService.STOP)
                return null
            }
        }
        return null
    }

    /** DISMISS_ALARM: a ringing alarm stops; otherwise the alarms asked for won't ring next time (a one-off is turned off). */
    private fun dismiss(ctx: Context, i: Intent, say: (String) -> Unit) {
        if (Ringing.alarm != null) { RingService.send(ctx, RingService.STOP); return }
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val on = Store.alarms(ctx).filter { it.on }
        val picked = when (i.getStringExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE)) {
            AlarmClock.ALARM_SEARCH_MODE_ALL -> on
            AlarmClock.ALARM_SEARCH_MODE_LABEL -> {
                val want = Words.fold(i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty())
                on.filter { want.isNotEmpty() && Words.fold(it.name).contains(want) }
            }
            AlarmClock.ALARM_SEARCH_MODE_TIME -> {
                var h = i.getIntExtra(AlarmClock.EXTRA_HOUR, -1)
                val m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
                if (i.hasExtra(AlarmClock.EXTRA_IS_PM)) h = h % 12 + if (i.getBooleanExtra(AlarmClock.EXTRA_IS_PM, false)) 12 else 0
                on.filter { it.hour == h && it.minute == m }
            }
            else -> listOfNotNull(Next.soonest(on, now, zone)?.first)
        }
        if (picked.isEmpty()) { say("No alarm like that is on"); return }
        for (a in picked) Next.ring(a, now, zone)?.let { Alarms.dismissEarly(ctx, a.id, it) }
        say(if (picked.size == 1) "Dismissed the alarm at ${Words.hm(picked[0].hour, picked[0].minute, Words.h24(ctx))}" else "Dismissed ${picked.size} alarms")
    }
}

/**
 * Where other apps' clock intents arrive: nothing of its own shows. It does what was asked, says so in a
 * short word, and opens Chime only when the asker wanted to see it.
 */
class IntentsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val open = try {
            Intents.handle(app, intent ?: Intent()) { s -> Toast.makeText(app, s, Toast.LENGTH_SHORT).show() }
        } catch (e: Exception) { null }
        if (open != null) {
            open.setClass(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            open.putExtras(intent ?: Intent())
            try { startActivity(open) } catch (e: Exception) { }
        }
        finish()
    }
}
