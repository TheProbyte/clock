package com.theprobyte.clock

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.time.Instant
import java.time.ZoneId

/**
 * The weather room: now (big, with its sky drawn), what it'll be at your next alarm, the next 12 hours as a
 * line of temperatures with rain chances under it, and the next days with their highs and lows as bars.
 * Swipe the room up to ask again (`HomeScreen`'s pull, `PullSun`); tap anything for more about it. Where
 * it's for is the quiet word at the top; Use where you are is in now's menu.
 */
class WeatherRoom(home: HomeScreen) : Room(home) {
    override val title = "Weather"

    override fun aside(): String {
        val f = Weather.forecast(ctx) ?: return if (Weather.fetching) "Asking…" else ""
        return Weather.placeName(ctx)
    }

    private fun ago(got: Long): String {
        val mins = ((System.currentTimeMillis() - got) / 60_000L).toInt()
        return when {
            mins < 2 -> "just now"
            mins < 60 -> "$mins min ago"
            else -> "${mins / 60} h ago"
        }
    }

    private fun ask(force: Boolean) {
        Weather.refresh(ctx, force) { if (home.isAttachedToWindow && home.roomAs<WeatherRoom>() === this) home.refresh() }
    }

    override fun create(v: View) { ask(true); home.refresh() }

    override val pulls get() = Weather.forecast(ctx) != null

    override fun pull(done: (Boolean) -> Unit): Boolean {
        if (Weather.fetching) return false
        // Screenshots: the demo never asks; it only takes a moment, as asking would.
        if (Weather.demo != null) { home.postDelayed({ done(true) }, 1400L); return true }
        ChimeApp.prefs(ctx).weatherAt = 0L
        Weather.refresh(ctx, true) { done(Weather.trouble == null) }
        return Weather.fetching
    }

    override fun build(into: LinearLayout) {
        ask(false)
        val f = Weather.forecast(ctx)
        if (f == null) {
            if (Weather.fetching) {
                into.addView(Ui.text(ctx, "Asking for the weather…", 15f, Fonts.body, Retro.DIM).apply { gravity = Gravity.CENTER }, Ui.lp(top = (40 * d).toInt(), bottom = (40 * d).toInt()))
            } else {
                val mark = EmptyMark(ctx).apply { glyph = Glyphs.G.SUN; asks = true; contentDescription = "Ask for the weather" }
                mark.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); create(it) }
                into.addView(mark, LinearLayout.LayoutParams((120 * d).toInt(), (104 * d).toInt()).apply { gravity = Gravity.CENTER_HORIZONTAL })
                into.addView(Ui.text(ctx, Weather.trouble ?: "No weather yet", 16f, Fonts.bodyMedium, Retro.INK).apply { gravity = Gravity.CENTER }, Ui.lp(top = (6 * d).toInt()))
                into.addView(Ui.text(ctx, "Tap the sun to ask", 14f, Fonts.body, Retro.DIM).apply { gravity = Gravity.CENTER }, Ui.lp(top = (2 * d).toInt(), bottom = (14 * d).toInt()))
            }
            return
        }
        into.addView(nowCard(f), Ui.lp(bottom = (10 * d).toInt()))
        alarmLine(f)?.let { into.addView(it, Ui.lp(bottom = (10 * d).toInt())) }
        val hv = HoursView(ctx, f)
        into.addView(hv, Ui.lp(bottom = (10 * d).toInt()))
        Hold.attach(hv, tap = true) { rx, _ -> hv.hourAt(rx)?.let { hourMenu(hv, f, it) } }
        val dv = DaysView(ctx, f)
        Hold.attach(dv, tap = true) { _, ry -> dv.dayAt(ry)?.let { dayMenu(dv, f, it) } }
        into.addView(dv, Ui.lp(bottom = (8 * d).toInt()))
        if (opening) { hv.reveal(); dv.reveal() }
    }

    private fun nowCard(f: Weather.Forecast): View {
        val n = f.now
        val sky = Weather.sky(n.code)
        val tint = when (sky) {
            Weather.Sky.CLEAR, Weather.Sky.PARTLY -> if (n.day) Retro.MUSTARD else Retro.TEAL
            Weather.Sky.STORM -> Retro.BRICK
            Weather.Sky.RAIN, Weather.Sky.DRIZZLE, Weather.Sky.SNOW -> Retro.TEAL
            else -> Retro.INK
        }
        val c = Ui.hbox(ctx)
        c.gravity = Gravity.CENTER_VERTICAL
        c.background = Glass(26 * d, d, null, Glass.Depth.FLOAT).apply { glow = Retro.withAlpha(tint, 0.55f); glowX = 60 * d; glowY = 50 * d }
        c.setPadding((14 * d).toInt(), (14 * d).toInt(), (18 * d).toInt(), (14 * d).toInt())
        c.addView(SkyArt(ctx, n.code, n.day), LinearLayout.LayoutParams((84 * d).toInt(), (84 * d).toInt()).apply { rightMargin = (10 * d).toInt() })
        val temp = Ui.text(ctx, "${n.temp}°", 60f, Fonts.display, Retro.INK).apply { fontFeatureSettings = "tnum"; includeFontPadding = false }
        c.addView(temp)
        // Arriving, the temperature counts up (or down) to now's from a little way off.
        if (opening && Motion.on) Motion.count(temp, n.temp + if (n.temp >= 0) -12 else 12, n.temp) { "$it°" }
        val col = Ui.vbox(ctx)
        col.gravity = Gravity.END
        val today = f.days.firstOrNull()
        col.addView(Ui.text(ctx, Weather.words(n.code, n.day), 16f, Fonts.bodyMedium, Retro.INK).apply { gravity = Gravity.END; maxLines = 2 })
        col.addView(Ui.text(ctx, "Feels like ${n.feels}°", 13f, Fonts.body, Retro.DIM).apply { gravity = Gravity.END; fontFeatureSettings = "tnum" }, Ui.lp(top = (2 * d).toInt()))
        if (today != null) col.addView(Ui.text(ctx, "High ${today.high}° · low ${today.low}°", 13f, Fonts.body, Retro.DIM).apply { gravity = Gravity.END; fontFeatureSettings = "tnum" })
        col.addView(Ui.text(ctx, "Wind ${n.wind} ${if (f.mph) "mph" else "km/h"} · ${n.humidity}% damp", 12f, Fonts.body, Retro.FAINT).apply { gravity = Gravity.END; fontFeatureSettings = "tnum"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        c.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = (8 * d).toInt() })
        c.contentDescription = "Now ${n.temp} degrees, ${Weather.words(n.code, n.day)}. Tap for more, or swipe up to ask again"
        Ui.pressable(c, 0.97f)
        Hold.attach(c, tap = true) { _, _ -> nowMenu(c, f) }
        nowCardView = c
        return c
    }

    private var nowCardView: View? = null

    /** Opens now's details, as a hold would (for screenshots). */
    fun demoHold() { val c = nowCardView ?: return; Weather.forecast(ctx)?.let { nowMenu(c, it) } }

    private fun unit(f: Weather.Forecast) = if (f.mph) "mph" else "km/h"

    /** Now, held: how it feels, the wind and damp, today's rain and light, and asking again. */
    private fun nowMenu(anchor: View, f: Weather.Forecast): Held {
        val n = f.now
        val today = f.days.firstOrNull()
        val facts = ArrayList<Pair<String, String>>()
        facts.add("${n.feels}°" to "Feels like")
        facts.add("${n.humidity}%" to "Damp")
        facts.add("${n.wind} ${unit(f)}" to "Wind")
        if (today != null) {
            facts.add("${today.rain}%" to "Rain today")
            facts.add("${today.high}° / ${today.low}°" to "High and low")
            if (today.rise > 0L) {
                facts.add(Words.clock(ctx, today.rise) to "Sunrise")
                facts.add(Words.clock(ctx, today.set) to "Sunset")
            }
        }
        facts.add(ago(f.got).replaceFirstChar { it.uppercase() } to "Asked")
        val rows = ArrayList<MenuPop.Row>()
        rows.add(MenuPop.Row("Ask again", Glyphs.G.RESTORE) { create(anchor) })
        if (!Weather.located(ctx)) rows.add(MenuPop.Row("Use where you are", Glyphs.G.PIN) {
            host.ask(Manifest.permission.ACCESS_COARSE_LOCATION) { ok -> if (ok) { ChimeApp.prefs(ctx).weatherAt = 0L; ask(true) }; home.refresh() }
        })
        val header = Facts.view(ctx, "${n.temp}° · " + Weather.words(n.code, n.day), Weather.placeName(ctx), facts)
        return MenuPop(ctx, anchor, rows, host::note, beside = true, header = header).also { it.open(home) }
    }

    private fun hourMenu(anchor: View, f: Weather.Forecast, h: Weather.Hour): Held {
        val facts = listOf("${h.temp}°" to "Temperature", "${h.rain}%" to "Chance of rain", (if (h.day) "Day" else "Night") to "Light")
        val header = Facts.view(ctx, Words.day(h.at, System.currentTimeMillis()).replaceFirstChar { it.uppercase() } + ", " + Words.clock(ctx, h.at),
            Weather.words(h.code, h.day), facts)
        return MenuPop(ctx, anchor, listOf(MenuPop.Row("Ask again", Glyphs.G.RESTORE) { create(anchor) }), host::note, beside = true, header = header).also { it.open(home) }
    }

    private fun dayMenu(anchor: View, f: Weather.Forecast, day: Weather.Day): Held {
        val facts = ArrayList<Pair<String, String>>()
        facts.add("${day.high}°" to "High")
        facts.add("${day.low}°" to "Low")
        facts.add("${day.rain}%" to "Chance of rain")
        if (day.rise > 0L && day.set > day.rise) {
            facts.add(Words.clock(ctx, day.rise) to "Sunrise")
            facts.add(Words.clock(ctx, day.set) to "Sunset")
            val m = ((day.set - day.rise) / 60_000L).toInt()
            facts.add("${m / 60} h ${m % 60} min" to "Daylight")
        }
        val date = Instant.ofEpochMilli(day.at + 12 * 3600_000L).atZone(ZoneId.systemDefault()).toLocalDate()
        val title = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) + ", " +
            date.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) + " " + date.dayOfMonth
        val header = Facts.view(ctx, title, Weather.words(day.code), facts, if (day.rain >= 50) Retro.TEAL else Retro.MUSTARD)
        return MenuPop(ctx, anchor, listOf(MenuPop.Row("Ask again", Glyphs.G.RESTORE) { create(anchor) }), host::note, beside = true, header = header).also { it.open(home) }
    }

    /** "At your 6:30 AM alarm: 31°, light snow", when the next alarm is within the forecast. */
    private fun alarmLine(f: Weather.Forecast): View? {
        val now = System.currentTimeMillis()
        val next = Next.soonest(Store.alarms(ctx), now, ZoneId.systemDefault()) ?: return null
        val h = Weather.hourAt(f, next.second) ?: return null
        val row = Ui.hbox(ctx)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
        row.addView(SkyArt(ctx, h.code, h.day), LinearLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt()).apply { rightMargin = (8 * d).toInt() })
        val rain = if (h.rain >= 30) ", ${h.rain}% rain" else ""
        row.addView(Ui.text(ctx, "At your ${Words.clock(ctx, next.second)} alarm: ${h.temp}°, ${Weather.words(h.code, h.day).lowercase()}$rain", 14f, Fonts.body, Retro.INK).apply {
            fontFeatureSettings = "tnum"; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        return row
    }

    /** Where it's for, and the way to let it follow the phone. */
}

/**
 * A sky, drawn: a sun with rays (or a moon by night), clouds, rain as slanted strokes, snow as dots, a bolt
 * for storms, lines for fog. The same drawing at every size (now's big one, the hours', the days').
 */
object WeatherArt {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val bite = Path()

    fun draw(c: Canvas, code: Int, day: Boolean, cx: Float, cy: Float, s: Float) {
        val sky = Weather.sky(code)
        val u = s / 24f
        val cloudy = sky != Weather.Sky.CLEAR
        // The sun or moon: alone in the middle, or peeking from behind a cloud.
        if (sky == Weather.Sky.CLEAR || sky == Weather.Sky.PARTLY) {
            val (bx, by, br) = if (cloudy) Triple(cx + 3 * u, cy - 4 * u, 5f * u) else Triple(cx, cy, 6.5f * u)
            if (day) {
                p.style = Paint.Style.FILL
                p.color = Retro.withAlpha(Retro.MUSTARD, 0.22f)
                c.drawCircle(bx, by, br * 1.7f, p)
                p.color = Retro.MUSTARD
                c.drawCircle(bx, by, br, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.6f * u
                for (k in 0 until 8) {
                    val a = Math.PI / 4 * k
                    val ca = kotlin.math.cos(a).toFloat(); val sa = kotlin.math.sin(a).toFloat()
                    c.drawLine(bx + ca * br * 1.45f, by + sa * br * 1.45f, bx + ca * br * 1.85f, by + sa * br * 1.85f, p)
                }
            } else {
                p.style = Paint.Style.FILL
                p.color = Retro.withAlpha(Retro.INK, 0.9f)
                path.reset(); bite.reset()
                path.addCircle(bx, by, br, Path.Direction.CW)
                bite.addCircle(bx + br * 0.55f, by - br * 0.4f, br * 0.85f, Path.Direction.CW)
                path.op(bite, Path.Op.DIFFERENCE)
                c.drawPath(path, p)
            }
        }
        if (cloudy && sky != Weather.Sky.FOG) {
            val oy = if (sky == Weather.Sky.PARTLY) 3 * u else if (sky == Weather.Sky.CLOUD) 0f else -3 * u
            path.reset()
            path.addCircle(cx - 4 * u, cy + oy + 1 * u, 4.2f * u, Path.Direction.CW)
            path.addCircle(cx + 1.5f * u, cy + oy - 1.5f * u, 5.6f * u, Path.Direction.CW)
            path.addCircle(cx + 6.5f * u, cy + oy + 1.5f * u, 3.6f * u, Path.Direction.CW)
            path.addRoundRect(cx - 8.2f * u, cy + oy + 1 * u, cx + 10.1f * u, cy + oy + 5.2f * u, 2.1f * u, 2.1f * u, Path.Direction.CW)
            p.style = Paint.Style.FILL
            p.color = if (sky == Weather.Sky.STORM) Retro.blend(Retro.INK, Retro.BG, 0.45f) else Retro.blend(Retro.INK, Retro.BG, 0.12f)
            c.drawPath(path, p)
            val below = cy + oy + 7.5f * u
            p.strokeWidth = 1.5f * u
            when (sky) {
                Weather.Sky.RAIN, Weather.Sky.DRIZZLE -> {
                    p.style = Paint.Style.STROKE
                    p.color = Retro.TEAL
                    val n = if (sky == Weather.Sky.RAIN) 3 else 2
                    for (k in 0 until n) { val x = cx - 3.5f * u + k * (if (n == 3) 4.5f else 6f) * u; c.drawLine(x + 1 * u, below, x - 0.6f * u, below + 4 * u, p) }
                }
                Weather.Sky.SNOW -> {
                    p.style = Paint.Style.FILL
                    p.color = Retro.INK
                    for (k in 0 until 3) c.drawCircle(cx - 4 * u + k * 4.5f * u, below + 1.5f * u + (k % 2) * 2 * u, 1.1f * u, p)
                }
                Weather.Sky.STORM -> {
                    p.style = Paint.Style.FILL
                    p.color = Retro.MUSTARD
                    path.reset()
                    path.moveTo(cx + 1 * u, below - 1 * u); path.lineTo(cx - 2.5f * u, below + 3.5f * u); path.lineTo(cx, below + 3.5f * u)
                    path.lineTo(cx - 1.5f * u, below + 7 * u); path.lineTo(cx + 3 * u, below + 2 * u); path.lineTo(cx + 0.5f * u, below + 2 * u); path.close()
                    c.drawPath(path, p)
                }
                else -> {}
            }
        }
        if (sky == Weather.Sky.FOG) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.8f * u
            p.color = Retro.withAlpha(Retro.INK, 0.75f)
            for (k in 0 until 3) { val y = cy - 4 * u + k * 4 * u; c.drawLine(cx - 8 * u + (k % 2) * 2 * u, y, cx + 8 * u - (k % 2) * 2 * u, y, p) }
        }
    }
}

/** One sky, drawn to fit. */
@SuppressLint("ViewConstructor")
class SkyArt(ctx: Context, private val code: Int, private val day: Boolean) : View(ctx) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) = WeatherArt.draw(c, code, day, width / 2f, height / 2f, minOf(width, height).toFloat())
}

/**
 * The next 12 hours in a glass panel: each hour's sky along the top, the temperature as a soft line with
 * every other hour's number on it, rain chances as teal bars along the bottom, the hours under them.
 */
@SuppressLint("ViewConstructor")
class HoursView(ctx: Context, f: Weather.Forecast) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val hours = f.hours.filter { it.at >= System.currentTimeMillis() - 30 * 60_000L }.take(12)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val path = Path()
    private val area = Path()
    private val rf = RectF()
    private val grow = Spring(1f, 70f, 1f)
    private val clock = Motion.Clock()

    private val spot = IntArray(2)

    /** The hour under a finger at [rawX] on the screen. */
    fun hourAt(rawX: Float): Weather.Hour? {
        if (hours.isEmpty()) return null
        getLocationOnScreen(spot)
        val step = (width - 28 * d) / hours.size
        val i = ((rawX - spot[0] - 14 * d) / step).toInt().coerceIn(0, hours.size - 1)
        return hours[i]
    }

    /** The line draws itself in from now, the hours' skies and words coming with it. */
    fun reveal() {
        if (!Motion.on) return
        grow.snap(0f); grow.to(1f, 120L, clock.nowMs); clock.rest(); postInvalidateOnAnimation()
    }

    init {
        background = Glass(22 * d, d)
        contentDescription = "Next hours: " + hours.take(6).joinToString(", ") { "${Words.clock(context, it.at)} ${it.temp} degrees" }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (148 * d).toInt())

    override fun onDraw(c: Canvas) {
        if (hours.size < 2) return
        if (grow.value < 1f && grow.step(clock.dt(), clock.nowMs)) postInvalidateOnAnimation()
        val gk = grow.value.coerceIn(0f, 1f)
        if (gk < 1f) { c.save(); c.clipRect(0f, 0f, width * gk + 8 * d, height.toFloat()) }
        drawHours(c)
        if (gk < 1f) c.restore()
    }

    private fun drawHours(c: Canvas) {
        val l = 14 * d
        val r = width - 14 * d
        val step = (r - l) / hours.size
        val top = 50 * d
        val bottom = 92 * d
        val lo = hours.minOf { it.temp }
        val hi = hours.maxOf { it.temp }
        fun y(t: Int) = if (hi == lo) (top + bottom) / 2 else bottom - (bottom - top) * (t - lo) / (hi - lo).toFloat()
        fun x(i: Int) = l + step * i + step / 2
        // Skies.
        for ((i, h) in hours.withIndex()) if (i % 2 == 0) WeatherArt.draw(c, h.code, h.day, x(i), 22 * d, 22 * d)
        // The line, with a soft light under it.
        path.reset(); area.reset()
        for ((i, h) in hours.withIndex()) {
            val px = x(i); val py = y(h.temp)
            if (i == 0) { path.moveTo(px, py); area.moveTo(px, bottom + 6 * d); area.lineTo(px, py) }
            else {
                val qx = x(i - 1); val qy = y(hours[i - 1].temp)
                path.cubicTo((qx + px) / 2, qy, (qx + px) / 2, py, px, py)
                area.cubicTo((qx + px) / 2, qy, (qx + px) / 2, py, px, py)
            }
        }
        area.lineTo(x(hours.size - 1), bottom + 6 * d); area.close()
        fill.shader = android.graphics.LinearGradient(0f, top, 0f, bottom + 6 * d, Retro.withAlpha(Retro.MUSTARD, 0.18f), Retro.withAlpha(Retro.MUSTARD, 0f), android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(area, fill)
        fill.shader = null
        line.strokeWidth = 2.2f * d
        line.color = Retro.withAlpha(Retro.MUSTARD, 0.9f)
        c.drawPath(path, line)
        words.typeface = Fonts.bodyMedium
        words.textSize = 12 * d
        for ((i, h) in hours.withIndex()) {
            val px = x(i); val py = y(h.temp)
            fill.color = if (i == 0) Retro.INK else Retro.MUSTARD
            c.drawCircle(px, py, (if (i == 0) 4f else 2.4f) * d, fill)
            if (i % 2 == 0) { words.color = Retro.INK; c.drawText("${h.temp}°", px, py - 9 * d, words) }
            // Rain chance.
            if (h.rain >= 10) {
                val bh = 14 * d * h.rain / 100f
                fill.color = Retro.withAlpha(Retro.TEAL, 0.75f)
                rf.set(px - 3 * d, bottom + 24 * d - bh, px + 3 * d, bottom + 24 * d)
                c.drawRoundRect(rf, 3 * d, 3 * d, fill)
            }
        }
        words.typeface = Fonts.body
        words.textSize = 10.5f * d
        words.color = Retro.DIM
        val h24 = Words.h24(context)
        for ((i, h) in hours.withIndex()) if (i % 3 == 0) {
            val t = Instant.ofEpochMilli(h.at).atZone(ZoneId.systemDefault())
            val label = if (i == 0) "Now" else if (h24) "${t.hour}:00" else Words.hm(t.hour, 0, false).replace(":00", "")
            c.drawText(label, x(i), height - 10 * d, words)
        }
    }
}

/**
 * The next days in a glass panel, a row each: the day, its sky, the chance of rain when it's likely, and
 * its low to high as a bar on the week's scale (cool to warm), today's with a dot for now.
 */
@SuppressLint("ViewConstructor")
class DaysView(ctx: Context, private val f: Weather.Forecast) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val days = f.days.take(5)
    private val rowH = 40 * d
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()
    private val grow = Array(5) { Spring(1f, 150f, 0.72f) }
    private val clock = Motion.Clock()
    private var growing = false

    private val spot = IntArray(2)

    /** The day under a finger at [rawY] on the screen. */
    fun dayAt(rawY: Float): Weather.Day? {
        if (days.isEmpty()) return null
        getLocationOnScreen(spot)
        val i = ((rawY - spot[1] - 6 * d) / rowH).toInt().coerceIn(0, days.size - 1)
        return days[i]
    }

    /** Each day's bar grows out from its middle, one after another. */
    fun reveal() {
        if (!Motion.on) return
        val now = clock.nowMs
        for ((i, g) in grow.withIndex()) { g.snap(0f); g.to(1f, 180L + 70L * i, now) }
        growing = true
        clock.rest()
        postInvalidateOnAnimation()
    }

    init {
        background = Glass(22 * d, d)
        contentDescription = days.joinToString(". ") { "${name(it)}, ${Weather.words(it.code)}, ${it.low} to ${it.high} degrees" }
    }

    private fun name(day: Weather.Day): String {
        val z = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(day.at + 12 * 3600_000L).atZone(z).toLocalDate()
        val today = java.time.LocalDate.now(z)
        return when (date) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
        }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (days.size * rowH + 12 * d).toInt())

    override fun onDraw(c: Canvas) {
        if (days.isEmpty()) return
        if (growing) {
            val dt = clock.dt(); val now = clock.nowMs
            var still = false
            for (g in grow) still = g.step(dt, now) or still
            if (still) postInvalidateOnAnimation() else growing = false
        }
        val lo = days.minOf { it.low }
        val hi = days.maxOf { it.high }.coerceAtLeast(lo + 1)
        val padX = 16 * d
        val barL = width * 0.52f
        val barR = width - padX - 30 * d
        for ((i, day) in days.withIndex()) {
            val mid = 6 * d + i * rowH + rowH / 2
            words.textAlign = Paint.Align.LEFT
            words.typeface = Fonts.bodyMedium
            words.textSize = 14 * d
            words.color = Retro.INK
            c.drawText(name(day), padX, mid + 5 * d, words)
            WeatherArt.draw(c, day.code, true, width * 0.34f, mid, 24 * d)
            if (day.rain >= 30) {
                words.typeface = Fonts.body
                words.textSize = 11 * d
                words.color = Retro.TEAL
                words.textAlign = Paint.Align.LEFT
                c.drawText("${day.rain}%", width * 0.34f + 14 * d, mid + 4 * d, words)
            }
            // Low to high on the week's scale.
            words.typeface = Fonts.body
            words.textSize = 13 * d
            words.color = Retro.DIM
            words.textAlign = Paint.Align.RIGHT
            c.drawText("${day.low}°", barL - 8 * d, mid + 5 * d, words)
            words.textAlign = Paint.Align.LEFT
            words.color = Retro.INK
            c.drawText("${day.high}°", barR + 8 * d, mid + 5 * d, words)
            rf.set(barL, mid - 2.5f * d, barR, mid + 2.5f * d)
            bar.shader = null
            bar.color = Retro.withAlpha(Retro.INK, 0.07f)
            c.drawRoundRect(rf, 3 * d, 3 * d, bar)
            val a0 = barL + (barR - barL) * (day.low - lo) / (hi - lo).toFloat()
            val b0 = maxOf(barL + (barR - barL) * (day.high - lo) / (hi - lo).toFloat(), a0 + 5 * d)
            val gk = grow[i.coerceAtMost(4)].value
            val m0 = (a0 + b0) / 2
            val a = m0 + (a0 - m0) * gk
            val b = m0 + (b0 - m0) * gk
            rf.set(a, mid - 2.5f * d, maxOf(b, a + 0.5f * d), mid + 2.5f * d)
            bar.color = android.graphics.Color.WHITE
            bar.shader = android.graphics.LinearGradient(barL, 0f, barR, 0f, Retro.TEAL, Retro.MUSTARD, android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(rf, 3 * d, 3 * d, bar)
            bar.shader = null
            if (i == 0) {
                val nx = barL + (barR - barL) * ((f.now.temp - lo) / (hi - lo).toFloat()).coerceIn(0f, 1f)
                bar.color = Retro.BG
                c.drawCircle(nx, mid, 5 * d, bar)
                bar.color = Retro.INK
                c.drawCircle(nx, mid, 3.5f * d, bar)
            }
            if (i > 0) {
                bar.color = Retro.withAlpha(Retro.INK, 0.05f)
                c.drawRect(padX, mid - rowH / 2, width - padX, mid - rowH / 2 + 1 * d, bar)
            }
        }
    }
}

/**
 * The sun under the weather as it's pulled up (`HomeScreen`'s lift): it rises from behind the dock with
 * the page, its 12 rays lighting one after another and the whole of it turning with the pull; past the line
 * it glows. Let go there, it turns on its own while a small cloud drifts across it ([spin]); when the answer
 * comes its rays burst outward and fade as a ring of light spreads, and it sinks back behind the dock
 * ([finish]). Drawn only while something on it moves.
 */
class PullSun(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clock = Motion.Clock()
    /** How far the page is lifted (px), and where the dock's top is: the sun sits in the gap between. */
    var lift = 0f
        set(v) { field = v; invalidate() }
    var dockTop = 0f
    /** Asking: it turns by itself, and [shown] holds it up while the page sinks. */
    var busy = false
        private set
    private val turn = Motion.gentle(0f)
    private var spinFrom = 0L
    private val cloud = Motion.gentle(0f)
    /** The burst at the end: 0 → 1. */
    private val burst = Motion.gentle(0f)
    private var bursting = false
    private var good = true
    /** How up it is while asking (1) and sinking after (to 0); otherwise it follows [lift]. */
    private val held = Motion.gentle(0f)

    init { isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun spin() {
        busy = true; bursting = false
        spinFrom = clock.nowMs
        held.snap(1f)
        cloud.snap(0f); cloud.to(1f)
        clock.rest()
        invalidate()
    }

    fun finish(ok: Boolean) {
        if (!busy) return
        good = ok
        bursting = true
        burst.snap(0f); burst.to(1f)
        cloud.to(0f)
        held.to(0f, 260L, clock.nowMs)
        if (!Motion.on) stop()
        invalidate()
    }

    fun stop() {
        busy = false; bursting = false
        held.snap(0f); burst.snap(0f); cloud.snap(0f)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val dt = clock.dt(); val now = clock.nowMs
        var moving = false
        if (busy) moving = held.step(dt, now) or cloud.step(dt, now) or burst.step(dt, now) or true
        if (bursting && burst.value >= 0.995f && held.value <= 0.005f) { busy = false; bursting = false; moving = false }
        val line = LINE * d
        // How up it is: with the page while pulled; while asking, held where the page rests, then sinking.
        val up = if (busy) (HOLD / LINE) * held.value.coerceIn(0f, 1.2f) else (lift / line)
        if (up <= 0.001f && !busy) { clock.rest(); return }
        val k = (lift / line).coerceIn(0f, 1f)
        val cx = width / 2f
        val cy = dockTop + 26 * d - up * line * 0.86f
        val r = (8f + 3f * if (busy) 1f else k) * d
        val spinDeg = if (busy) (now - spinFrom) * 0.22f else lift / d * 1.6f
        val lit = if (busy) 12 else (k * 12f).toInt()
        val b = if (bursting) burst.value.coerceIn(0f, 1f) else 0f
        val armed = busy || k >= 1f
        val sun = if (good || !bursting) Retro.MUSTARD else Retro.DIM

        // The glow round it: soft while pulled, brighter once it'll ask, a ring spreading as it bursts.
        if (armed) {
            glow.shader = null
            glow.color = Retro.withAlpha(sun, 0.16f * (1f - b))
            c.drawCircle(cx, cy, r * 3.2f, glow)
        }
        if (b > 0f && good) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f * d * (1f - b)
            p.color = Retro.withAlpha(sun, 0.6f * (1f - b))
            c.drawCircle(cx, cy, r * (1.6f + 4.5f * b), p)
            p.style = Paint.Style.FILL
        }
        // The rays: each lit in turn as it's pulled; asking, they breathe in a wave round it; bursting, they fly out.
        p.strokeWidth = 2.4f * d
        for (i in 0 until 12) {
            val a = Math.toRadians((i * 30f + spinDeg).toDouble())
            val on = if (i < lit) 1f else if (i == lit && !busy) (k * 12f - lit).coerceIn(0f, 1f) else 0f
            if (on <= 0f) continue
            val wave = if (busy && !bursting) 0.75f + 0.25f * kotlin.math.sin((now - spinFrom) / 140f - i * 0.52f) else 1f
            val r1 = r + (4f + 10f * b) * d + 18 * d * b
            val r2 = r1 + 7 * d * on * wave * (1f - 0.4f * b)
            p.color = Retro.withAlpha(sun, (if (armed) 0.95f else 0.6f) * on * (1f - b))
            val ca = kotlin.math.cos(a).toFloat(); val sa = kotlin.math.sin(a).toFloat()
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r2, cy + sa * r2, p)
        }
        // The sun.
        p.color = Retro.withAlpha(sun, (0.55f + 0.45f * if (armed) 1f else k) * (1f - 0.6f * b))
        c.drawCircle(cx, cy, r * (1f - 0.35f * b), p)
        // A small cloud drifting across it while it asks, gone again when the answer comes.
        val cl = cloud.value.coerceIn(0f, 1f)
        if (busy && cl > 0.01f) {
            val drift = ((now - spinFrom) / 1000f) * 6 * d
            val x = cx - 34 * d + 26 * d * cl + drift - 30 * d * b
            val y = cy + 7 * d
            p.color = Retro.withAlpha(Retro.blend(Retro.INK, Retro.BG, 0.25f), 0.9f * cl * (1f - b))
            c.drawCircle(x, y, 7 * d, p)
            c.drawCircle(x + 9 * d, y - 4 * d, 9 * d, p)
            c.drawCircle(x + 19 * d, y, 7 * d, p)
            c.drawRect(x, y, x + 19 * d, y + 7 * d, p)
        }
        if (moving && isShown) postInvalidateOnAnimation() else clock.rest()
    }

    companion object {
        /** Where a pull asks again, and where the page rests while it asks (dp). */
        const val LINE = 96f
        const val HOLD = 72f
    }
}
