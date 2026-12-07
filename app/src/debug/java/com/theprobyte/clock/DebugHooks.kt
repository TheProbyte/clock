package com.theprobyte.clock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Debug builds only (never in what's installed from Releases): CI opens each screen over made-up alarms,
 * timers and a stopwatch with `am start ... --es shot <name>` and takes a screenshot, so every build can
 * be looked at before it reaches the phone. The made-up things live in memory only (`Store.useDemo`).
 */
object DebugHooks {
    fun handle(a: MainActivity, i: Intent?) {
        val shot = i?.getStringExtra("shot") ?: return
        i.removeExtra("shot")
        // The CI emulator's software graphics stop dead on the eased many-step fade: a plain one for screenshots.
        Ease.simple = true
        ChimeApp.prefs(a).autoCheckUpdates = false
        // Made-up weather, so no shot ever asks Open-Meteo.
        Weather.demo = demoWeather(); Weather.demoPlace = "Indianapolis"
        Timers.onDial = 0L
        ChimeApp.prefs(a).songs = listOf("spotify:track:4uLU6hMCjMI75M1A2tKUQC" to "Saturday morning", "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M" to "Slow wake")
        if (shot == "first") { Store.useDemo(emptyList(), emptyList(), Stopwatch()); home(a, 0); return }
        if (shot == "home_empty") { Store.useDemo(emptyList(), emptyList(), Stopwatch()); home(a, 0); return }
        if (shot == "timers_empty") { Store.useDemo(emptyList(), emptyList(), Stopwatch()); home(a, 3); return }
        if (shot == "stopwatch_zero") { Store.useDemo(emptyList(), emptyList(), Stopwatch()); home(a, 2); return }
        if (shot == "world_empty") { Store.useDemo(emptyList(), emptyList(), Stopwatch()); ChimeApp.prefs(a).cities = emptyList(); home(a, 4); return }
        seed()
        go(a, shot)
    }

    /** Made-up things, set as if it were 11:10 at night (times are kept relative to now). */
    fun seed() {
        val now = System.currentTimeMillis()
        val el = SystemClock.elapsedRealtime()
        val alarms = listOf(
            Alarm(1L, 6, 30, Days.WEEKDAYS, "Wake up", on = true, sound = "made:dawn", soundName = "Dawn"),
            Alarm(2L, 8, 15, Days.WEEKEND, "Slow morning", on = true),
            Alarm(3L, 13, 0, 0, "Call the dentist", on = true, sound = "made:marimba", soundName = "Marimba"),
            Alarm(4L, 22, 30, Days.EVERY, "Wind down", on = false),
            Alarm(5L, 5, 45, Days.bit(java.time.DayOfWeek.TUESDAY) or Days.bit(java.time.DayOfWeek.THURSDAY), "Run", on = true),
        )
        // The run's next one is skipped.
        alarms[4].skip = Next.occurrence(alarms[4], now, java.time.ZoneId.systemDefault()) ?: 0L
        val pasta = Timer(10L, "Pasta", 10 * 60_000L).apply { start(el - 4 * 60_000L - 12_000L, now - 4 * 60_000L - 12_000L) }
        val tea = Timer(11L, "Tea", 4 * 60_000L).apply { left = 2 * 60_000L + 30_000L }
        val bread = Timer(12L, "", 45 * 60_000L).apply { start(el - 5 * 60_000L, now - 5 * 60_000L) }
        val watch = Stopwatch(running = true, startedAt = el - 192_300L, before = 0L).apply {
            laps.addAll(listOf(61_800L, 118_400L, 183_100L))
        }
        Store.useDemo(alarms, listOf(pasta, tea, bread), watch)
        demoCities = listOf("tokyo-jap", "indianapolis-uni", "london-uni", "sydney-aus", "reykjavik-ice")
    }

    /** The world clock's made-up cities (Settings keeps the real ones; these are put back after). */
    private var demoCities: List<String> = emptyList()

    private fun home(a: MainActivity, room: Int): HomeScreen {
        a.hideKeyboard()
        a.undo.dismiss()
        val h = HomeScreen(a)
        a.replaceAll(h)
        h.go(room, animate = false)
        return h
    }

    private fun go(a: MainActivity, shot: String) {
        when (shot) {
            "home" -> home(a, 0)
            "menu" -> { val h = home(a, 0); h.postDelayed({ h.roomAs<AlarmsRoom>()?.demoMenu() }, 700) }
            "shade" -> {
                home(a, 0)
                // What the shade holds on a usual evening: the 2-hour notice, a timer running, the stopwatch.
                val next = Store.alarm(a, 2L)!!
                Notify.soon(a, next, System.currentTimeMillis() + 95 * 60_000L)
                Notify.timers(a)
                Notify.stopwatch(a)
            }
            "weather" -> home(a, 1)
            "swipe_mid" -> { val h = home(a, 2); h.postDelayed({ h.demoSwipe(0.45f) }, 900) }
            "swipe_land" -> { val h = home(a, 2); h.postDelayed({ h.demoLetGo(0.45f) }, 900) }
            "band_held" -> { val h = home(a, 0); h.postDelayed({ h.roomAs<AlarmsRoom>()?.demoDay() }, 900) }
            "weather_held" -> { val h = home(a, 1); h.postDelayed({ h.roomAs<WeatherRoom>()?.demoHold() }, 900) }
            "weather_pull" -> { val h = home(a, 1); h.postDelayed({ h.demoPull() }, 1400) }
            "stopwatch_held" -> { val h = home(a, 2); h.postDelayed({ h.roomAs<StopwatchRoom>()?.demoHold() }, 900) }
            "timer_held" -> { val h = home(a, 3); h.postDelayed({ h.roomAs<TimersRoom>()?.demoHold() }, 900) }
            "city_held" -> { ChimeApp.prefs(a).cities = demoCities; val h = home(a, 4); h.postDelayed({ h.roomAs<WorldRoom>()?.demoHold() }, 900) }
            "timers" -> { Timers.onDial = 10L; home(a, 3) }
            "timer_set" -> { val h = home(a, 3); h.postDelayed({ h.roomAs<TimersRoom>()?.demoDial(25) }, 300) }
            "timer_drag" -> { Timers.onDial = 10L; val h = home(a, 3); h.postDelayed({ h.roomAs<TimersRoom>()?.demoDrag(80f) }, 1400) }
            "timer_lift" -> { Timers.onDial = 10L; val h = home(a, 3); h.postDelayed({ h.roomAs<TimersRoom>()?.demoLift(0.5f) }, 1400) }
            "stopwatch" -> home(a, 2)
            "world" -> { ChimeApp.prefs(a).cities = demoCities; home(a, 4) }
            "your_city" -> { home(a, 0); a.push(CityScreen(a, pick = true), slide = false) }
            "cities" -> { home(a, 4); val c = CityScreen(a); a.push(c, slide = false); c.postDelayed({ c.demoSearch("indiana") }, 400) }
            "timer_new" -> { val h = home(a, 3); h.postDelayed({ TimerSheet.open(a, h) { _, _ -> } }, 500) }
            "editor" -> { home(a, 0); a.push(EditorScreen(a, 1L), slide = false) }
            "spotify" -> {
                home(a, 0)
                val e = EditorScreen(a, 1L)
                a.push(e, slide = false)
                e.postDelayed({ SoundPick.spotify(a, e, "spotify:track:4uLU6hMCjMI75M1A2tKUQC") { _, _ -> } }, 500)
            }
            "sounds" -> { home(a, 0); val e = EditorScreen(a, 1L); a.push(e, slide = false); e.postDelayed({ e.demoSounds() }, 600) }
            "editor_new" -> { home(a, 0); a.push(EditorScreen(a, null), slide = false) }
            "settings" -> { home(a, 0); a.push(SettingsScreen(a), slide = false) }
            "settings_search" -> {
                home(a, 0)
                val s = SettingsScreen(a)
                a.push(s, slide = false)
                s.postDelayed({ s.demoSearch("snooze") }, 400)
            }
            else -> {
                val page = SettingsPage.values().firstOrNull { "settings_" + it.name.lowercase() == shot }
                home(a, 0)
                if (page != null) { a.push(SettingsScreen(a), slide = false); a.push(SettingsPageScreen(a, page), slide = false) }
            }
        }
    }

    /** A cold, clearing day: light snow now, sun later, a milder weekend. */
    private fun demoWeather(): Weather.Forecast {
        val now = System.currentTimeMillis()
        val hour0 = now - now % 3600_000L
        val z = java.time.ZoneId.systemDefault()
        val hours = (0 until 48).map { k ->
            val at = hour0 + k * 3600_000L
            val h = java.time.Instant.ofEpochMilli(at).atZone(z).hour
            val day = h in 8..16
            val temp = (30 + 6 * kotlin.math.sin((h - 9) / 24.0 * 2 * Math.PI)).toInt()
            val code = when { k < 3 -> 71; k < 6 -> 3; k < 12 -> 2; else -> if (day) 0 else 1 }
            Weather.Hour(at, temp, code, if (k < 3) 70 - k * 15 else if (k < 6) 20 else 0, day)
        }
        val today = java.time.LocalDate.now(z)
        val days = listOf(Triple(73, 35, 27), Triple(2, 38, 24), Triple(0, 44, 29), Triple(61, 47, 36), Triple(3, 41, 33), Triple(0, 39, 28)).mapIndexed { k, (code, hi, lo) ->
            val start = today.plusDays(k.toLong()).atStartOfDay(z).toInstant().toEpochMilli()
            Weather.Day(start, code, hi, lo, if (code == 73) 80 else if (code == 61) 60 else 5, start + 7 * 3600_000L + 51 * 60_000L, start + 17 * 3600_000L + 21 * 60_000L)
        }
        return Weather.Forecast(now - 4 * 60_000L, Weather.Now(31, 24, 71, java.time.Instant.ofEpochMilli(now).atZone(z).hour in 8..16, 10, 81), hours, days, true, true)
    }
}

/** Rings a made-up alarm or timer for the ringing screen's screenshot (`--es what ring_alarm|ring_timer|stop`). */
class DebugRing : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val what = intent.getStringExtra("what") ?: "ring_alarm"
        if (what == "stop") { RingService.send(context, RingService.STOP); return }
        val i = Intent(context, RingService::class.java).setAction(RingService.DEBUG)
        when (what) {
            "ring_timer" -> i.putExtra("timer", true).putExtra("label", "Pasta")
            else -> i.putExtra("label", "Wake up")
        }
        context.startForegroundService(i)
    }

}
