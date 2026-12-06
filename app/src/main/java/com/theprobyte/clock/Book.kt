package com.theprobyte.clock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import java.time.ZoneId

/**
 * Booking with Android. The soonest alarm goes to [AlarmManager.setAlarmClock]: Android shows it in the
 * status bar, and neither Doze nor battery saving can hold it back. Its 2-hour notice and the soonest
 * timer are exact alarms (USE_EXACT_ALARM). Everything is booked afresh on every change, at every start,
 * after a restart, a new time or time zone, and an update, so nothing booked can go stale.
 */
object Book {
    const val ACTION_RING = "com.theprobyte.clock.RING"
    const val ACTION_SOON = "com.theprobyte.clock.SOON"
    const val ACTION_TIMER = "com.theprobyte.clock.TIMER_DONE"
    const val EXTRA_IDS = "ids"
    const val EXTRA_AT = "at"

    /** Two hours before an alarm, a quiet notice offers Dismiss early. */
    const val NOTICE_MS = 2L * 3600_000L

    /** Why the last booking happened, and what it booked (Settings › Help can say; debug logs it). */
    @Volatile var last = ""
        private set

    private fun pi(ctx: Context, code: Int, i: Intent) =
        PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Books the next alarm, its notice and the next timer. Safe to call any time, from anywhere. */
    @Synchronized
    fun all(ctx: Context, why: String) {
        if (Store.demo) return
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        tidy(app, now)
        val alarms = Store.alarms(app)
        val soon = Next.soonest(alarms, now, zone)

        // The next alarm, for the alarm clock (every alarm due at that minute rings together).
        val ringIntent = Intent(app, RingReceiver::class.java).setAction(ACTION_RING)
        if (soon == null) {
            am.cancel(pi(app, 1, ringIntent))
        } else {
            val at = soon.second
            val ids = alarms.filter { Next.ring(it, now, zone) == at }.map { it.id }.toLongArray()
            ringIntent.putExtra(EXTRA_IDS, ids).putExtra(EXTRA_AT, at)
            val show = PendingIntent.getActivity(app, 2, Intent(app, MainActivity::class.java).setAction(Intents.SHOW_ALARMS_INSIDE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi(app, 1, ringIntent))
            } catch (e: SecurityException) {
                // USE_EXACT_ALARM can't be taken away, but if it ever is, an exact alarm in Doze is next best.
                try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(app, 1, ringIntent)) } catch (x: Exception) { }
            }
        }

        // Its notice, 2 hours before (or now, if it's nearer than that).
        val soonIntent = Intent(app, SoonReceiver::class.java).setAction(ACTION_SOON)
        if (soon == null || soon.first.snoozedTo > now) {
            am.cancel(pi(app, 3, soonIntent))
            if (soon == null || soon.first.snoozedTo <= now) Notify.cancelSoon(app)
        } else {
            val noticeAt = soon.second - NOTICE_MS
            if (noticeAt <= now) {
                am.cancel(pi(app, 3, soonIntent))
                Notify.soon(app, soon.first, soon.second)
            } else {
                Notify.cancelSoon(app)
                try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, noticeAt, pi(app, 3, soonIntent)) } catch (e: SecurityException) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, noticeAt, pi(app, 3, soonIntent))
                }
            }
        }

        // The soonest timer (the rest are booked in turn as each one rings).
        val elapsed = SystemClock.elapsedRealtime()
        val timerIntent = Intent(app, TimerReceiver::class.java).setAction(ACTION_TIMER)
        val nextTimer = Store.timers(app).filter { it.running && !it.ringing }.minByOrNull { it.endsAt }
        if (nextTimer == null) am.cancel(pi(app, 4, timerIntent))
        else {
            val at = nextTimer.endsAt.coerceAtLeast(elapsed + 50)
            try { am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(app, 4, timerIntent)) } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(app, 4, timerIntent))
            }
        }
        Notify.timers(app)

        last = "$why: " + (soon?.let { "alarm ${it.first.id} at ${it.second}" } ?: "no alarm") + (nextTimer?.let { ", timer ${it.id}" } ?: "")
        if (ChimeApp.debuggable(app)) android.util.Log.i("Chime", "Booked ($last)")
    }

    /** A skip or a snooze whose time has gone by is forgotten, quietly. */
    private fun tidy(ctx: Context, now: Long) {
        val stale = Store.alarms(ctx).filter { (it.skip in 1 until now) || (it.snoozedTo in 1 until now - 60_000L && Ringing.current.none { r -> r.alarmId == it.id }) }
        if (stale.isEmpty()) return
        Store.quietly(ctx) { list ->
            for (a in list) {
                if (a.skip in 1 until now) a.skip = 0L
                if (a.snoozedTo in 1 until now - 60_000L && Ringing.current.none { r -> r.alarmId == a.id }) a.snoozedTo = 0L
            }
        }
    }

    /** The next alarm to ring, with when (for Settings and home). */
    fun nextAlarm(ctx: Context): Pair<Alarm, Long>? = Next.soonest(Store.alarms(ctx), System.currentTimeMillis(), ZoneId.systemDefault())

    /** After a restart the phone's time-since-start begins again: running timers and the stopwatch are found from the wall clock. */
    fun afterRestart(ctx: Context) {
        val elapsed = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        if (Store.stopwatch(ctx).running) Store.editStopwatch(ctx) { it.afterRestart(elapsed, wall) }
        if (Store.timers(ctx).none { it.running }) return
        Store.editTimers(ctx, "restart") { l -> for (t in l) t.afterRestart(elapsed, wall) }
    }
}
