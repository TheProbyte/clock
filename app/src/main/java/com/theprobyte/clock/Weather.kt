package com.theprobyte.clock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * The weather, from Open-Meteo (free, no account, the same as Pane): what it's like now, the next hours and
 * the next days. All Chime sends is a place to 2 decimals (about a kilometre): the bundled city of the
 * phone's time zone, or, once you allow it, the phone's rough location. Nothing else ever goes with it.
 * The answer is kept (device-protected storage) and asked for again after half an hour.
 */
object Weather {
    const val HOST = "api.open-meteo.com"

    enum class Sky { CLEAR, PARTLY, CLOUD, FOG, DRIZZLE, RAIN, SNOW, STORM }

    class Now(val temp: Int, val feels: Int, val code: Int, val day: Boolean, val wind: Int, val humidity: Int)
    class Hour(val at: Long, val temp: Int, val code: Int, val rain: Int, val day: Boolean)
    class Day(val at: Long, val code: Int, val high: Int, val low: Int, val rain: Int, val rise: Long, val set: Long)
    class Forecast(val got: Long, val now: Now, val hours: List<Hour>, val days: List<Day>, val fahrenheit: Boolean, val mph: Boolean)

    /** Reads Open-Meteo's answer (asked for with `timeformat=unixtime`). Plain JVM: tested in `WeatherTest`. */
    fun parse(body: String, got: Long): Forecast {
        val j = JSONObject(body)
        val units = j.optJSONObject("current_units")
        val f = units?.optString("temperature_2m", "")?.contains("F") == true
        val mph = units?.optString("wind_speed_10m", "")?.contains("mp") == true
        val c = j.getJSONObject("current")
        fun r(a: Double) = Math.round(a).toInt()
        val now = Now(r(c.getDouble("temperature_2m")), r(c.optDouble("apparent_temperature", c.getDouble("temperature_2m"))),
            c.optInt("weather_code", 0), c.optInt("is_day", 1) == 1, r(c.optDouble("wind_speed_10m", 0.0)), c.optInt("relative_humidity_2m", 0))
        val hours = ArrayList<Hour>()
        j.optJSONObject("hourly")?.let { h ->
            val t = h.getJSONArray("time")
            val temp = h.getJSONArray("temperature_2m")
            val code = h.optJSONArray("weather_code")
            val rain = h.optJSONArray("precipitation_probability")
            val day = h.optJSONArray("is_day")
            for (i in 0 until t.length()) hours.add(Hour(t.getLong(i) * 1000, r(temp.getDouble(i)), code?.optInt(i, 0) ?: 0,
                rain?.optInt(i, 0) ?: 0, (day?.optInt(i, 1) ?: 1) == 1))
        }
        val days = ArrayList<Day>()
        j.optJSONObject("daily")?.let { dd ->
            val t = dd.getJSONArray("time")
            fun arr(k: String): JSONArray? = dd.optJSONArray(k)
            for (i in 0 until t.length()) days.add(Day(t.getLong(i) * 1000, arr("weather_code")?.optInt(i, 0) ?: 0,
                r(arr("temperature_2m_max")?.optDouble(i, 0.0) ?: 0.0), r(arr("temperature_2m_min")?.optDouble(i, 0.0) ?: 0.0),
                arr("precipitation_probability_max")?.optInt(i, 0) ?: 0,
                (arr("sunrise")?.optLong(i, 0L) ?: 0L) * 1000, (arr("sunset")?.optLong(i, 0L) ?: 0L) * 1000))
        }
        return Forecast(got, now, hours, days, f, mph)
    }

    fun sky(code: Int): Sky = when (code) {
        0, 1 -> Sky.CLEAR
        2 -> Sky.PARTLY
        3 -> Sky.CLOUD
        45, 48 -> Sky.FOG
        51, 53, 55, 56, 57 -> Sky.DRIZZLE
        61, 63, 65, 66, 67, 80, 81, 82 -> Sky.RAIN
        71, 73, 75, 77, 85, 86 -> Sky.SNOW
        95, 96, 99 -> Sky.STORM
        else -> Sky.CLOUD
    }

    /** What it's like, in a few words ("Light snow", "Partly cloudy"). */
    fun words(code: Int, day: Boolean = true): String = when (code) {
        0 -> if (day) "Sunny" else "Clear"
        1 -> if (day) "Mostly sunny" else "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53 -> "Drizzle"
        55 -> "Heavy drizzle"
        56, 57 -> "Freezing drizzle"
        61 -> "Light rain"
        63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71 -> "Light snow"
        73 -> "Snow"
        75 -> "Heavy snow"
        77 -> "Snow grains"
        80 -> "Showers"
        81 -> "Heavy showers"
        82 -> "Downpours"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorms"
        96, 99 -> "Storms with hail"
        else -> "Cloudy"
    }

    /** The hour nearest [ms] in the forecast, if it reaches that far. */
    fun hourAt(f: Forecast, ms: Long): Hour? = f.hours.minByOrNull { kotlin.math.abs(it.at - ms) }?.takeIf { kotlin.math.abs(it.at - ms) <= 45 * 60_000L }

    // ---- Where, and asking ----

    class Place(val name: String, val lat: Double, val lon: Double, val located: Boolean)

    fun located(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Your city, if you picked one (and the phone's clock is on its time); else the phone's rough location
     * (named after the nearest bundled city), once allowed; else the city of its time zone.
     */
    fun place(ctx: Context): Place {
        val zone = java.time.ZoneId.systemDefault()
        Cities.byId(ChimeApp.prefs(ctx).homeCity)?.let { c ->
            if (Cities.sameClock(java.time.ZoneId.of(c.zone), zone, System.currentTimeMillis())) return Place(c.name, c.lat, c.lon, false)
        }
        if (located(ctx)) try {
            val lm = ctx.getSystemService(LocationManager::class.java)
            var best: android.location.Location? = null
            for (p in lm?.getProviders(true) ?: emptyList()) {
                val l = lm?.getLastKnownLocation(p) ?: continue
                if (best == null || l.time > best.time) best = l
            }
            if (best != null) {
                val near = Cities.ALL.minByOrNull { distKm(it.lat, it.lon, best.latitude, best.longitude) }
                val name = if (near != null && distKm(near.lat, near.lon, best.latitude, best.longitude) < 60) near.name else "Where you are"
                return Place(name, best.latitude, best.longitude, true)
            }
        } catch (e: SecurityException) { }
        val c = Cities.here(zone)
        return Place(c.name, c.lat, c.lon, false)
    }

    private fun distKm(a: Double, b: Double, c: Double, d: Double): Double {
        val x = Math.toRadians(d - b) * kotlin.math.cos(Math.toRadians((a + c) / 2))
        val y = Math.toRadians(c - a)
        return kotlin.math.sqrt(x * x + y * y) * 6371
    }

    /** For screenshots: a made-up forecast, never asked for. */
    @Volatile var demo: Forecast? = null
    @Volatile var demoPlace: String? = null
    private var cachedBody: String? = null
    private var cached: Forecast? = null
    @Volatile var fetching = false
        private set
    /** What went wrong last time, in words, or null. */
    @Volatile var trouble: String? = null
        private set

    fun forecast(ctx: Context): Forecast? {
        demo?.let { return it }
        val p = ChimeApp.prefs(ctx)
        val body = p.weatherJson ?: return null
        if (body != cachedBody) {
            cached = try { parse(body, p.weatherAt) } catch (e: Exception) { null }
            cachedBody = body
        }
        return cached
    }

    fun placeName(ctx: Context): String = demoPlace ?: ChimeApp.prefs(ctx).weatherPlace.ifEmpty { place(ctx).name }

    /** Asks again if what's kept is older than half an hour ([force]: now). [done] hears, on the main thread, when it's back. */
    fun refresh(ctx: Context, force: Boolean, done: () -> Unit) {
        if (demo != null) return
        // Already asking: asked for again, it hears the same answer.
        if (fetching) { if (force) waiting.add(done); return }
        val p = ChimeApp.prefs(ctx)
        if (!force && p.weatherJson != null && System.currentTimeMillis() - p.weatherAt < 30 * 60_000L) return
        val app = ctx.applicationContext
        val where = place(app)
        val us = Locale.getDefault().country in setOf("US", "LR", "MM")
        val url = String.format(Locale.US,
            "https://$HOST/v1/forecast?latitude=%.2f&longitude=%.2f" +
                "&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,relative_humidity_2m" +
                "&hourly=temperature_2m,weather_code,precipitation_probability,is_day&forecast_hours=48" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset&forecast_days=6" +
                "&timezone=auto&timeformat=unixtime&temperature_unit=%s&wind_speed_unit=%s",
            where.lat, where.lon, if (us) "fahrenheit" else "celsius", if (us) "mph" else "kmh")
        fetching = true
        val main = Handler(Looper.getMainLooper())
        Thread {
            var body: String? = null
            var why: String? = null
            try {
                val u = URL(url)
                if (u.host != HOST) throw IllegalStateException()
                val c = u.openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.instanceFollowRedirects = false
                if (c.responseCode != 200) why = "The weather service didn't answer just now"
                else body = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect()
                if (body != null) parse(body, 0L)
            } catch (e: Exception) {
                body = null
                why = why ?: "Can't reach the weather: is the phone online?"
            }
            main.post {
                fetching = false
                trouble = why
                if (body != null) {
                    p.weatherJson = body
                    p.weatherAt = System.currentTimeMillis()
                    p.weatherPlace = where.name
                }
                done()
                val also = ArrayList(waiting); waiting.clear()
                for (w in also) w()
            }
        }.start()
    }

    /** Those who asked again while an answer was already on its way. */
    private val waiting = ArrayList<() -> Unit>()
}
