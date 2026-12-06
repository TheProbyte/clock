package com.theprobyte.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Chime's notifications, all quiet but the ringing one: ringing (its full-screen intent brings the ringing
 * screen over the lock screen), the 2-hour notice with Dismiss early, a missed alarm, timers running and
 * the stopwatch. Ringing ones say the alarm's name only on the phone's own screen, never on a locked one's.
 */
object Notify {
    const val RINGING = 1
    const val SOON = 2
    const val TIMERS = 3
    const val STOPWATCH = 4
    private const val MISSED = 100

    private const val CH_RING = "ringing"
    private const val CH_SOON = "soon"
    private const val CH_MISSED = "missed"
    private const val CH_RUNNING = "running"

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun channels(ctx: Context) {
        val nm = nm(ctx) ?: return
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_RING, "Ringing", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "An alarm or timer ringing. Its sound is Chime's own, on the alarm stream"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(CH_SOON, "Coming up", NotificationManager.IMPORTANCE_LOW).apply {
                description = "2 hours before an alarm, with Dismiss early"
            },
            NotificationChannel(CH_MISSED, "Missed", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "An alarm that rang its whole length without being stopped"
            },
            NotificationChannel(CH_RUNNING, "Timers and stopwatch", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Timers counting down and the stopwatch running"
                setShowBadge(false)
            },
        ))
    }

    fun post(ctx: Context, id: Int, n: Notification) {
        try { nm(ctx)?.notify(id, n) } catch (e: SecurityException) { }
    }

    fun cancel(ctx: Context, id: Int) { nm(ctx)?.cancel(id) }

    private fun open(ctx: Context, code: Int, action: String? = null): PendingIntent =
        PendingIntent.getActivity(ctx, code, Intent(ctx, MainActivity::class.java).setAction(action ?: Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun act(ctx: Context, code: Int, action: String, id: Long = 0L, at: Long = 0L): PendingIntent =
        PendingIntent.getBroadcast(ctx, code, Intent(ctx, ActionReceiver::class.java).setAction(action)
            .putExtra(ActionReceiver.EXTRA_ID, id).putExtra(ActionReceiver.EXTRA_AT, at), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun service(ctx: Context, code: Int, action: String): PendingIntent =
        PendingIntent.getService(ctx, code, Intent(ctx, RingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun color(n: Notification.Builder) = n.setColor(0xFFE8B53A.toInt())

    // ---- Ringing ----

    /** What's ringing, with the ringing screen as its full-screen intent; Snooze and Stop in the shade. */
    fun ringing(ctx: Context): Notification {
        val screen = PendingIntent.getActivity(ctx, 10, Intent(ctx, RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val a = Ringing.alarm
        val timers = Ringing.timers
        val title = when {
            a != null -> Words.clock(ctx, a.time) + (if (a.label.isNotEmpty()) " · ${a.label}" else "")
            timers.isNotEmpty() -> Timers.doneWords(timers.map { it.label })
            else -> "Ringing"
        }
        val b = Notification.Builder(ctx, CH_RING)
            .setSmallIcon(if (a == null && timers.isNotEmpty()) R.drawable.ic_timer else R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(if (a != null) "Alarm" else "Timer")
            .setCategory(if (a != null) Notification.CATEGORY_ALARM else Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, if (a != null) "Snooze" else "+1 min", service(ctx, 11, RingService.SNOOZE)).build())
            .addAction(Notification.Action.Builder(null, "Stop", service(ctx, 12, RingService.STOP)).build())
        color(b)
        return b.build()
    }

    // ---- The 2-hour notice ----

    fun soon(ctx: Context, a: Alarm, at: Long) {
        val b = Notification.Builder(ctx, CH_SOON)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Alarm at ${Words.clock(ctx, at)}")
            .setContentText(if (a.name.isNotEmpty()) a.name else Words.day(at, System.currentTimeMillis()).replaceFirstChar { it.uppercase() })
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open(ctx, 20))
            .setTimeoutAfter((at - System.currentTimeMillis()).coerceAtLeast(1000L))
            .addAction(Notification.Action.Builder(null, "Dismiss early", act(ctx, 21, ActionReceiver.DISMISS, a.id, at)).build())
        color(b)
        post(ctx, SOON, b.build())
    }

    fun cancelSoon(ctx: Context) = cancel(ctx, SOON)

    // ---- Missed ----

    fun missed(ctx: Context, r: Ringing.Rung) {
        val what = if (r.alarmId != 0L) "Missed alarm, ${Words.clock(ctx, r.time)}" else "Missed timer"
        val b = Notification.Builder(ctx, CH_MISSED)
            .setSmallIcon(if (r.alarmId != 0L) R.drawable.ic_notify else R.drawable.ic_timer)
            .setContentTitle(what)
            .setContentText(r.label.ifEmpty { "It rang for ${ChimeApp.prefs(ctx).ringFor} min and stopped by itself" })
            .setWhen(r.since).setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(open(ctx, 30))
        color(b)
        post(ctx, MISSED + (r.alarmId xor r.timerId).toInt().and(0xFFFF), b.build())
    }

    // ---- Timers ----

    /** One quiet notification while timers run: the soonest counts down, with +1 min and Stop. */
    fun timers(ctx: Context) {
        val running = Store.timers(ctx).filter { it.running }.sortedBy { it.endsAt }
        val t = running.firstOrNull()
        if (t == null || Store.demo && !ChimeApp.debuggable(ctx)) { cancel(ctx, TIMERS); return }
        val endsWall = System.currentTimeMillis() + (t.endsAt - SystemClock.elapsedRealtime())
        val b = Notification.Builder(ctx, CH_RUNNING)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(t.label.ifEmpty { "Timer" } + if (running.size > 1) " and ${running.size - 1} more" else "")
            .setContentText("Ends at ${Words.clock(ctx, endsWall)}")
            .setUsesChronometer(true).setChronometerCountDown(true).setWhen(endsWall).setShowWhen(true)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setContentIntent(open(ctx, 40, Intents.SHOW_TIMERS_INSIDE))
            .addAction(Notification.Action.Builder(null, "+1 min", act(ctx, 41, ActionReceiver.TIMER_ADD, t.id)).build())
            .addAction(Notification.Action.Builder(null, "Stop", act(ctx, 42, ActionReceiver.TIMER_STOP, t.id)).build())
        color(b)
        post(ctx, TIMERS, b.build())
    }

    // ---- The stopwatch ----

    /** While the stopwatch has time on it (running or paused), a quiet notification with Lap and Pause. */
    fun stopwatch(ctx: Context) {
        val s = Store.stopwatch(ctx)
        val elapsed = SystemClock.elapsedRealtime()
        if (!s.running && s.before == 0L) { cancel(ctx, STOPWATCH); return }
        val startWall = System.currentTimeMillis() - s.total(elapsed)
        val b = Notification.Builder(ctx, CH_RUNNING)
            .setSmallIcon(R.drawable.ic_stopwatch)
            .setContentTitle(if (s.running) "Stopwatch" else "Stopwatch, paused at ${Words.span(s.total(elapsed), tenths = true)}")
            .setContentText(if (s.laps.isEmpty()) (if (s.running) "Running" else "Tap to carry on") else "Lap ${s.laps.size + 1}")
            .setUsesChronometer(s.running).setWhen(startWall).setShowWhen(s.running)
            .setOngoing(s.running).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setContentIntent(open(ctx, 50, Intents.SHOW_STOPWATCH_INSIDE))
        if (s.running) b.addAction(Notification.Action.Builder(null, "Lap", act(ctx, 51, ActionReceiver.WATCH_LAP)).build())
        b.addAction(Notification.Action.Builder(null, if (s.running) "Pause" else "Carry on", act(ctx, 52, ActionReceiver.WATCH_TOGGLE)).build())
        color(b)
        post(ctx, STOPWATCH, b.build())
    }

    /** Times in notifications follow Settings' 12 or 24 hours. */
    fun refresh(ctx: Context) {
        timers(ctx)
        stopwatch(ctx)
        Book.all(ctx, "hours")
    }
}
