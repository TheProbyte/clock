package com.theprobyte.clock

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

/** What's ringing right now: alarms and timers, in the order they started (main thread only). */
object Ringing {
    /** One thing ringing: an alarm ([alarmId]) or a timer ([timerId]); [label] is what the screen says. */
    class Rung(val alarmId: Long = 0L, val timerId: Long = 0L, val label: String, val time: Long, val since: Long = System.currentTimeMillis())

    val current = ArrayList<Rung>()
    private val listeners = ArrayList<() -> Unit>()

    val alarm: Rung? get() = current.firstOrNull { it.alarmId != 0L }
    val timers: List<Rung> get() = current.filter { it.timerId != 0L }

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun tell() = listeners.toList().forEach { it() }
}

/**
 * Ringing: a foreground service (Android 14's systemExempted type, open to alarm clocks; media playback if
 * the phone says no), with a wake lock, the sound on the alarm stream rising gently ([Ringer]), vibration,
 * and a notification whose full-screen intent brings the ringing screen over the lock screen. Every alarm
 * and timer that's due rings here together. After Settings' ring length it stops by itself and leaves a
 * "missed" notification.
 */
class RingService : Service() {
    companion object {
        const val ALARMS = "com.theprobyte.clock.ring.ALARMS"
        const val TIMERS = "com.theprobyte.clock.ring.TIMERS"
        const val STOP = "com.theprobyte.clock.ring.STOP"
        const val SNOOZE = "com.theprobyte.clock.ring.SNOOZE"
        const val DEBUG = "com.theprobyte.clock.ring.DEBUG"

        /** Stop or Snooze from the ringing screen, the notification or another app. */
        fun send(ctx: Context, action: String) {
            if (Ringing.current.isEmpty() && action != DEBUG) return
            try { ctx.startService(Intent(ctx, RingService::class.java).setAction(action)) } catch (e: Exception) { }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var ringer: Ringer? = null
    private var buzzing = false
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Into the foreground at once, whatever came: Android ends a service started this way that doesn't.
        foreground()
        when (intent?.action) {
            ALARMS -> alarms(intent.getLongArrayExtra(Book.EXTRA_IDS) ?: LongArray(0), intent.getLongExtra(Book.EXTRA_AT, System.currentTimeMillis()))
            TIMERS -> timers()
            DEBUG -> debug(intent.getStringExtra("label") ?: "Wake up", intent.getBooleanExtra("timer", false))
            STOP -> { stopAll(missed = false); return START_NOT_STICKY }
            SNOOZE -> { snooze(intent.getIntExtra("minutes", 0)); return START_NOT_STICKY }
        }
        if (Ringing.current.isEmpty()) { finish(); return START_NOT_STICKY }
        ring()
        return START_NOT_STICKY
    }

    private fun foreground() {
        val n = Notify.ringing(this)
        try {
            startForeground(Notify.RINGING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } catch (e: Exception) {
            try { startForeground(Notify.RINGING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) } catch (x: Exception) { }
        }
        inForeground = true
    }

    /** The alarms booked for [at]: each one that's still on and due rings, and the next ones are booked. */
    private fun alarms(ids: LongArray, at: Long) {
        val now = System.currentTimeMillis()
        // The ids were worked out when it was booked, and booking happens again on every change: still on is enough.
        val due = Store.alarms(this).filter { a -> a.id in ids && a.on }
        if (due.isEmpty()) return
        for (a in due) {
            if (Ringing.current.any { it.alarmId == a.id }) continue
            Ringing.current.add(Ringing.Rung(alarmId = a.id, label = a.name, time = at))
        }
        // A one-off alarm is done once it rings; a snooze is used up; the next ring is booked straight away.
        Store.edit(this, "rang") { l ->
            for (a in l) if (due.any { it.id == a.id }) {
                if (!a.repeats) a.on = false
                a.snoozedTo = 0L
                if (a.skip in 1..now) a.skip = 0L
            }
        }
        Notify.cancelSoon(this)
    }

    /** Every running timer whose time is up rings. */
    private fun timers() {
        val elapsed = SystemClock.elapsedRealtime()
        val done = Store.timers(this).filter { it.running && it.endsAt <= elapsed + 1000L }
        if (done.isEmpty()) { Book.all(this, "timer early"); return }
        Store.editTimers(this, "timer done") { l -> for (t in l) if (done.any { it.id == t.id }) { t.ringing = true; t.running = false; t.left = 0L } }
        for (t in done) if (Ringing.current.none { it.timerId == t.id })
            Ringing.current.add(Ringing.Rung(timerId = t.id, label = t.label, time = System.currentTimeMillis()))
    }

    /** Screenshots: a made-up alarm (or timer) rings with nothing booked or saved. */
    private fun debug(label: String, timer: Boolean) {
        if (!ChimeApp.debuggable(this)) return
        Ringing.current.add(if (timer) Ringing.Rung(timerId = -1L, label = label, time = System.currentTimeMillis())
            else Ringing.Rung(alarmId = -1L, label = label, time = System.currentTimeMillis()))
    }

    private fun ring() {
        val pm = getSystemService(PowerManager::class.java)
        if (wake == null) wake = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Chime:ringing")?.apply {
            setReferenceCounted(false)
        }
        val prefs = ChimeApp.prefs(this)
        wake?.acquire((prefs.ringFor + 2) * 60_000L)
        val a = Ringing.alarm?.let { r -> Store.alarm(this, r.alarmId) }
        if (ringer == null) {
            val r = Ringer(this) { vibrate(force = true) }
            ringer = r
            // An alarm's own sound and rise; a timer's is the one in Settings (Chime's marimba unless changed), at once.
            if (Ringing.alarm != null) r.start(a?.sound ?: "", if (a?.gentle != false) prefs.rise else 0)
            else r.start(prefs.timerSound, 0)
        }
        if (a?.vibrate != false || Ringing.alarm == null) vibrate(force = false)
        Notify.post(this, Notify.RINGING, Notify.ringing(this))
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, prefs.ringFor * 60_000L)
        Ringing.tell()
    }

    private fun vibrate(force: Boolean) {
        if (buzzing && !force) return
        buzzing = true
        val v = getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 700, 500, 700, 1100), 0)
        try { v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)) } catch (e: Exception) { }
    }

    private val timeout = Runnable { stopAll(missed = true) }

    /** Stop: everything ringing stops. A timer that rang is done with, and goes. */
    private fun stopAll(missed: Boolean) {
        if (missed) for (r in Ringing.current) Notify.missed(this, r)
        val timerIds = Ringing.timers.map { it.timerId }
        // A timer that has rung is done with: it goes (stopped, or left to ring out).
        if (timerIds.isNotEmpty()) Store.editTimers(this, "timer done") { l -> l.removeAll { it.id in timerIds } }
        Ringing.current.clear()
        finish()
    }

    /** Snooze: alarms ring again after their snooze ([asked] minutes, if another app said); timers get another minute. */
    private fun snooze(asked: Int) {
        val now = System.currentTimeMillis()
        val prefs = ChimeApp.prefs(this)
        val alarmIds = Ringing.current.filter { it.alarmId > 0L }.map { it.alarmId }
        if (alarmIds.isNotEmpty()) Store.edit(this, "snooze") { l ->
            for (a in l) if (a.id in alarmIds) {
                val mins = if (asked in 1..120) asked else if (a.snooze > 0) a.snooze else prefs.snooze
                // On the minute it says ("snoozed to 6:40"), never sooner than the snooze.
                a.snoozedTo = (now + mins * 60_000L + 59_999L) / 60_000L * 60_000L
                a.on = true
            }
        }
        val timerIds = Ringing.timers.map { it.timerId }.filter { it > 0L }
        if (timerIds.isNotEmpty()) {
            val elapsed = SystemClock.elapsedRealtime()
            Store.editTimers(this, "timer +1") { l -> for (t in l) if (t.id in timerIds) t.addMinute(elapsed, now) }
        }
        Ringing.current.clear()
        finish()
    }

    private fun finish() {
        main.removeCallbacks(timeout)
        ringer?.stop()
        ringer = null
        if (buzzing) { try { getSystemService(VibratorManager::class.java)?.defaultVibrator?.cancel() } catch (e: Exception) { }; buzzing = false }
        Notify.cancel(this, Notify.RINGING)
        Ringing.tell()
        Store.drain()
        if (inForeground) stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        try { wake?.release() } catch (e: Exception) { }
    }

    override fun onDestroy() {
        ringer?.stop()
        main.removeCallbacks(timeout)
        try { wake?.release() } catch (e: Exception) { }
        super.onDestroy()
    }
}

/** The alarm clock went off: the ringing starts (allowed from the background for an alarm clock's alarm). */
class RingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Book.ACTION_RING) return
        val i = Intent(context, RingService::class.java).setAction(RingService.ALARMS)
            .putExtra(Book.EXTRA_IDS, intent.getLongArrayExtra(Book.EXTRA_IDS))
            .putExtra(Book.EXTRA_AT, intent.getLongExtra(Book.EXTRA_AT, System.currentTimeMillis()))
        context.startForegroundService(i)
    }
}

/** A timer's time is up. */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Book.ACTION_TIMER) return
        context.startForegroundService(Intent(context, RingService::class.java).setAction(RingService.TIMERS))
    }
}

/** Two hours to go: the quiet notice with Dismiss early. */
class SoonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Book.ACTION_SOON) return
        val next = Book.nextAlarm(context) ?: return
        if (next.second - System.currentTimeMillis() <= Book.NOTICE_MS + 60_000L) Notify.soon(context, next.first, next.second)
    }
}

/**
 * Restarted (before and after the first unlock), the time or time zone changed, or Chime updated:
 * everything is booked again.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED -> Book.afterRestart(context)
        }
        Book.all(context, intent.action?.substringAfterLast('.') ?: "boot")
        Notify.stopwatch(context)
    }
}

/** What the notifications' buttons do: Dismiss early, Stop and Snooze, a timer's +1 min and Stop, the stopwatch's Lap and Pause. */
class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val DISMISS = "com.theprobyte.clock.DISMISS_EARLY"
        const val TIMER_ADD = "com.theprobyte.clock.TIMER_ADD"
        const val TIMER_STOP = "com.theprobyte.clock.TIMER_STOP"
        const val WATCH_LAP = "com.theprobyte.clock.WATCH_LAP"
        const val WATCH_TOGGLE = "com.theprobyte.clock.WATCH_TOGGLE"
        const val EXTRA_ID = "id"
        const val EXTRA_AT = "at"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        try {
            when (intent.action) {
                DISMISS -> Alarms.dismissEarly(context, intent.getLongExtra(EXTRA_ID, 0L), intent.getLongExtra(EXTRA_AT, 0L))
                TIMER_ADD -> Timers.addMinute(context, intent.getLongExtra(EXTRA_ID, 0L))
                TIMER_STOP -> Timers.reset(context, intent.getLongExtra(EXTRA_ID, 0L))
                WATCH_LAP -> Store.editStopwatch(context) { it.lap(SystemClock.elapsedRealtime()) }
                WATCH_TOGGLE -> Store.editStopwatch(context) { s -> val e = SystemClock.elapsedRealtime(); if (s.running) s.pause(e) else s.start(e) }
            }
            Store.drain()
        } finally {
            pending.finish()
        }
    }
}
