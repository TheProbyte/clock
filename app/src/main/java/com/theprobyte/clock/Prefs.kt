package com.theprobyte.clock

import android.content.Context
import android.content.SharedPreferences

/**
 * Chime's settings: how it looks, feels and rings. Kept in the phone's device-protected storage, as the
 * alarms are, so an alarm after a restart rings with your snooze and rise before the phone is unlocked.
 */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = Disk.of(ctx).getSharedPreferences("chime_settings", Context.MODE_PRIVATE)

    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun long(k: String, d: Long) = sp.getLong(k, d)
    private fun put(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    private fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    private fun put(k: String, v: Long) = sp.edit().putLong(k, v).apply()

    // ---- Ringing ----

    /** What Snooze gives, in minutes (an alarm can have its own). */
    var snooze: Int
        get() = int("snooze", 10)
        set(v) = put("snooze", v)

    /** How long a gentle alarm takes to rise from quiet to full, in seconds. */
    var rise: Int
        get() = int("rise", 30)
        set(v) = put("rise", v)

    /** How long an alarm rings before it stops by itself and says it was missed, in minutes. */
    var ringFor: Int
        get() = int("ringFor", 10)
        set(v) = put("ringFor", v)

    /** The first day of the week in lists of days: 1 = Monday … 7 = Sunday (java.time's numbers); 0 = as the phone's language has it. */
    var weekStart: Int
        get() = int("weekStart", 0)
        set(v) = put("weekStart", v)

    /** 0 = as the phone says, 1 = 12-hour, 2 = 24-hour. */
    var hours: Int
        get() = int("hours", 0)
        set(v) = put("hours", v)

    // ---- Timers and the world ----

    /** What a timer rings with ("made:marimba" unless changed; the same kinds as an alarm's sound) and its name. */
    var timerSound: String
        get() = sp.getString("timerSound", null) ?: "made:marimba"
        set(v) = sp.edit().putString("timerSound", v).apply()
    var timerSoundName: String
        get() = sp.getString("timerSoundName", null) ?: ""
        set(v) = sp.edit().putString("timerSoundName", v).apply()

    /** The weather as Open-Meteo last gave it, when, and for where (`Weather`). */
    var weatherJson: String?
        get() = sp.getString("weatherJson", null)
        set(v) = sp.edit().putString("weatherJson", v).apply()
    var weatherAt: Long
        get() = long("weatherAt", 0L)
        set(v) = put("weatherAt", v)
    var weatherPlace: String
        get() = sp.getString("weatherPlace", null) ?: ""
        set(v) = sp.edit().putString("weatherPlace", v).apply()

    /** The city you live in (an id from [Cities]), or empty: the city of the phone's time zone. */
    var homeCity: String
        get() = sp.getString("homeCity", null) ?: ""
        set(v) = sp.edit().putString("homeCity", v).apply()

    /** Spotify songs you've named, kept to pick again for any alarm or the timers: link and name. */
    var songs: List<Pair<String, String>>
        get() = try {
            val a = org.json.JSONArray(sp.getString("songs", null) ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("uri") to o.optString("name") } }
        } catch (e: Exception) { emptyList() }
        set(v) = sp.edit().putString("songs", org.json.JSONArray().apply { for ((u, n) in v) put(org.json.JSONObject().put("uri", u).put("name", n)) }.toString()).apply()

    /** Keeps a named song (a link already kept gets the new name), newest first. */
    fun keepSong(uri: String, name: String) { songs = (listOf(uri to name) + songs.filter { it.first != uri }).take(20) }

    /** Timer lengths you've used, newest first, in seconds (the presets). */
    var presets: List<Int>
        get() = (sp.getString("presets", null) ?: "300,600,1500").split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString("presets", v.joinToString(",")).apply()

    fun used(seconds: Int) {
        presets = (listOf(seconds) + presets.filter { it != seconds }).take(6)
    }

    /** Your cities, in the order you keep them (ids from [Cities]). */
    var cities: List<String>
        get() = (sp.getString("cities", null) ?: "").split('|').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("cities", v.joinToString("|")).apply()

    // ---- Look and feel (as in Notes) ----

    /** 0 = off, 1 = one buzz, 2 = stronger. */
    var haptics: Int
        get() = int("haptics", 1)
        set(v) = put("haptics", v)

    /** Alarms and timers ring at the phone's full alarm volume, whatever it's set to (put back after). */
    var loud: Boolean
        get() = bool("loud", true)
        set(v) = put("loud", v)

    /** Pure black behind everything instead of Bloom's warm near-black. */
    var pureBlack: Boolean
        get() = bool("pureBlack", false)
        set(v) = put("pureBlack", v)

    /** The titles' font: one of [Fonts.NAMES]. */
    var appFont: Int
        get() = int("appFont", 0)
        set(v) = put("appFont", v)

    /** Colours from a photo you picked (Settings › Look), instead of Bloom's. */
    var wallColors: Boolean
        get() = bool("wallColors", false)
        set(v) = put("wallColors", v)

    var wallPhotoColors: IntArray?
        get() = sp.getString("wallPhoto", null)?.split(',')?.mapNotNull { it.toLongOrNull(16)?.toInt() }
            ?.takeIf { it.size >= 4 }?.toIntArray()
        set(v) = sp.edit().putString("wallPhoto", v?.joinToString(",") { Integer.toHexString(it) }).apply()

    /** Things scroll under a frosted dock (on), or a plain one (off, a little lighter to draw). */
    var frostedDock: Boolean
        get() = bool("frostedDock", true)
        set(v) = put("frostedDock", v)

    /** The room home was left on (0 alarms, 1 timers, 2 stopwatch, 3 world). */
    var room: Int
        get() = int("room", 0)
        set(v) = put("room", v)

    // ---- Updates and help ----

    /** Looks for a newer build on its own every few hours (only when Chime is open). */
    var autoCheckUpdates: Boolean
        get() = bool("autoUpdates", true)
        set(v) = put("autoUpdates", v)

    var lastUpdateCheck: Long
        get() = long("lastUpdateCheck", 0L)
        set(v) = put("lastUpdateCheck", v)

    /** A small meter at the top saying how smooth the last few seconds were (Settings › Help). */
    var showSmoothness: Boolean
        get() = bool("smoothness", false)
        set(v) = put("smoothness", v)
}

/** Where Chime keeps things: the device-protected storage, readable before the phone is first unlocked. */
object Disk {
    fun of(ctx: Context): Context = ctx.applicationContext.let { if (it.isDeviceProtectedStorage) it else it.createDeviceProtectedStorageContext() }
    fun dir(ctx: Context): java.io.File = of(ctx).filesDir
}
