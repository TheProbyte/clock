package com.theprobyte.clock

import android.annotation.SuppressLint
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The world clock: your cities, each a card with a little sky (the sun as high as it is there, or a moon
 * and stars), its time, how far ahead or behind it is, and its day as a line (daylight and night, now on
 * it). Hold one to move it or take it away; the dashed tile under them adds one.
 */
class WorldRoom(home: HomeScreen) : Room(home) {
    override val title = "World clock"

    override fun aside(): String {
        val zone = ZoneId.systemDefault()
        val here = Cities.home(ctx, zone).name.ifEmpty { zone.id.substringAfterLast('/').replace('_', ' ') }
        return "$here " + Words.clock(ctx, System.currentTimeMillis())
    }

    override fun create(v: View) = host.push(CityScreen(host))

    override fun build(into: LinearLayout) {
        val ids = ChimeApp.prefs(ctx).cities
        val cities = ids.mapNotNull { Cities.byId(it) }
        if (cities.isEmpty()) {
            ask(into, Glyphs.G.GLOBE, "No cities yet", "Tap the globe to add one")
            return
        }
        for ((i, c) in cities.withIndex()) into.addView(card(c, i, cities.size), Ui.lp(bottom = (8 * d).toInt()))
        into.addView(AddTile(ctx, "Add a city") { create(it) }.apply { across = true; least = (58 * d).toInt() }, Ui.lp(bottom = (4 * d).toInt()))
    }

    private fun card(c: Cities.City, index: Int, count: Int): View {
        val now = System.currentTimeMillis()
        val here = ZoneId.systemDefault()
        val there = ZoneId.of(c.zone)
        val light = Cities.light(c, now)
        val box = Ui.vbox(ctx)
        // Plain frosted glass: no light round the city's sky.
        box.background = Glass(24 * d, d)
        box.setPadding((14 * d).toInt(), (11 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
        val r = Ui.hbox(ctx)
        r.gravity = Gravity.CENTER_VERTICAL
        r.addView(SkyDot(ctx, c, now), LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt()).apply { rightMargin = (14 * d).toInt() })
        val col = Ui.vbox(ctx)
        col.addView(Ui.text(ctx, c.name, 17f, Fonts.bodyMedium, Retro.INK).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        val dayGap = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(here).toLocalDate(), Instant.ofEpochMilli(now).atZone(there).toLocalDate())
        val day = when (dayGap) { 1L -> " · tomorrow"; -1L -> " · yesterday"; else -> "" }
        col.addView(Ui.text(ctx, Cities.apart(now, there, here) + day, 13f, Fonts.body, Retro.DIM).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END },
            Ui.lp(top = (2 * d).toInt()))
        r.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val t = Instant.ofEpochMilli(now).atZone(there)
        val h24 = Words.h24(ctx)
        val timeBox = Ui.hbox(ctx)
        timeBox.gravity = Gravity.BOTTOM
        timeBox.addView(Ui.text(ctx, Words.hm(t.hour, t.minute, h24, suffix = false), 31f, Fonts.display, Retro.INK).apply { fontFeatureSettings = "tnum"; includeFontPadding = false })
        if (!h24) timeBox.addView(Ui.text(ctx, Words.ampm(t.hour), 12f, Fonts.bodyMedium, Retro.DIM), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { leftMargin = (4 * d).toInt(); bottomMargin = (4 * d).toInt() })
        r.addView(timeBox)
        box.addView(r)
        box.addView(DayLine(ctx, c, now), Ui.lp(top = (8 * d).toInt()))
        box.contentDescription = "${c.name}, ${Words.hm(t.hour, t.minute, h24)}, ${Cities.apart(now, there, here)}$day, " +
            when (light) { Cities.Light.DAY -> "day"; Cities.Light.DUSK -> "dusk"; Cities.Light.NIGHT -> "night" }
        box.isClickable = true
        Hold.attach(box, tap = true) { _, _ -> menu(box, c, index, count) }
        if (index == 0) firstCard = { menu(box, c, index, count) }
        return box
    }

    private var firstCard: (() -> Unit)? = null

    /** Opens the first city's details, as a hold would (for screenshots). */
    fun demoHold() { firstCard?.invoke() }

    private fun menu(anchor: View, c: Cities.City, i: Int, count: Int): Held {
        val prefs = ChimeApp.prefs(ctx)
        fun move(by: Int) {
            val l = prefs.cities.toMutableList()
            val at = l.indexOf(c.id)
            if (at < 0 || at + by !in l.indices) return
            l.removeAt(at); l.add(at + by, c.id)
            prefs.cities = l
            home.refresh()
        }
        val rows = ArrayList<MenuPop.Row>()
        if (i > 0) rows.add(MenuPop.Row("Move up", Glyphs.G.UNDO) { move(-1) })
        if (i < count - 1) rows.add(MenuPop.Row("Move down", Glyphs.G.DOWNLOAD) { move(1) })
        rows.add(MenuPop.Row("Take away", Glyphs.G.CLOSE, Retro.BRICK, gap = true) {
            val before = prefs.cities
            prefs.cities = before.filter { it != c.id }
            home.refresh()
            host.undo.show("${c.name} taken away") { prefs.cities = before; home.refresh() }
        })
        return MenuPop(ctx, anchor, rows, host::note, beside = true, header = facts(c)).also { it.open(home) }
    }

    /** A held city: its date and time, how far apart, and its sunrise, sunset and daylight today. */
    private fun facts(c: Cities.City): View {
        val now = System.currentTimeMillis()
        val there = ZoneId.of(c.zone)
        val t = Instant.ofEpochMilli(now).atZone(there)
        val h24 = Words.h24(ctx)
        val f = ArrayList<Pair<String, String>>()
        f.add(Words.hm(t.hour, t.minute, h24) to "There now")
        f.add(Cities.apart(now, there, ZoneId.systemDefault()).replaceFirstChar { it.uppercase() } to "From here")
        Cities.sunTimes(t.toLocalDate(), c.lat, c.lon, there)?.let { (rise, set) ->
            f.add(Words.hm(rise / 60, rise % 60, h24) to "Sunrise")
            f.add(Words.hm(set / 60, set % 60, h24) to "Sunset")
            val day = (set - rise).coerceAtLeast(0)
            f.add("${day / 60} h ${day % 60} min" to "Daylight")
        }
        f.add(t.zone.id.substringAfterLast('/').replace('_', ' ') + " time" to "Zone")
        val date = t.toLocalDate()
        val sub = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) + ", " +
            date.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) + " " + date.dayOfMonth
        val place = if (c.region.isNotEmpty()) "${c.name}, ${c.region}" else "${c.name}, ${c.country}"
        return Facts.view(ctx, place, sub, f, when (Cities.light(c, now)) { Cities.Light.DAY -> Retro.MUSTARD; Cities.Light.DUSK -> Retro.ORANGE; Cities.Light.NIGHT -> Retro.TEAL })
    }
}

/** Adding a city: every bundled city, found by typing in the dock (name, country or zone). */
@SuppressLint("ViewConstructor")
class CityScreen(host: MainActivity, private val pick: Boolean = false) : Screen(host) {
    private val d = resources.displayMetrics.density
    private val page = Page(context, bottomAlign = true)
    private val list = Ui.vbox(context)
    private val search = Ui.input(context, "Find a city")

    init {
        page.content.setPadding((14 * d).toInt(), (28 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        page.content.addView(Ui.title(context, if (pick) "Your city" else "Add a city", 30f), Ui.lp(bottom = ((if (pick) 4 else 14) * d).toInt()))
        if (pick) page.content.addView(Ui.text(context, "For the sun on the next 24 hours and the weather. Not there? Pick the nearest.", 13.5f, Fonts.body, Retro.DIM),
            Ui.lp(bottom = (14 * d).toInt()))
        page.content.addView(list, Ui.lp())
        val bar = Ui.hbox(context)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(RoundButton(context, Glyphs.G.BACK) { host.hideKeyboard(); host.pop() }.apply { contentDescription = "Back" })
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = build()
        })
        search.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        val pill = Ui.pill(context, null, search)
        pill.addView(GlyphTap(context, Glyphs.G.SEARCH, Retro.DIM) { host.showKeyboard(search) }, 0,
            LinearLayout.LayoutParams((26 * d).toInt(), (40 * d).toInt()).apply { rightMargin = (6 * d).toInt() })
        pill.minimumHeight = (52 * d).toInt()
        bar.addView(pill, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = (10 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))
        build()
    }

    /** Types into search, as you would (for screenshots). */
    fun demoSearch(q: String) = search.setText(q)

    override fun onBack(): Boolean {
        if (search.text.isNotEmpty()) { search.setText(""); host.hideKeyboard(); return true }
        return false
    }

    private fun build() {
        list.removeAllViews()
        val q = search.text.toString().trim()
        val prefs = ChimeApp.prefs(context)
        val mine = if (pick) emptySet() else prefs.cities.toSet()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        var found = Cities.find(q).filter { it.id !in mine }
        // Picking your own before typing: only the cities on the phone's clock.
        if (pick && q.isEmpty()) found = found.filter { Cities.sameClock(ZoneId.of(it.zone), zone, now) }
        if (found.isEmpty()) {
            list.addView(Ui.text(context, "No city called “$q” here. Try the country, or a nearby city", 15f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
            return
        }
        val h24 = Words.h24(context)
        if (pick) {
            // Nearest the thumb: the best match last, so it sits just above the dock.
            val rows = ArrayList<View>()
            if (prefs.homeCity.isNotEmpty() && q.isEmpty()) rows.add(Ui.row(context, "As the phone's time zone", Cities.here(zone, now).name, null) { choose(null) })
            for (c in found.take(80).reversed()) {
                val t = Instant.ofEpochMilli(now).atZone(ZoneId.of(c.zone))
                val on = c.id == prefs.homeCity
                rows.add(Ui.row(context, c.name, c.where + " · " + Words.hm(t.hour, t.minute, h24),
                    if (on) GlyphView(context, Glyphs.G.CHECK, Retro.MUSTARD).apply { layoutParams = LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()) } else null) { choose(c) })
            }
            list.addView(SettingsUi.group(context, rows), Ui.lp(bottom = (8 * d).toInt()))
            page.scroll.post { page.scroll.fullScroll(View.FOCUS_DOWN) }
            return
        }
        // Nearest the thumb: the best match last, so it sits just above the dock.
        val rows = found.take(80).reversed().map { c ->
            val t = Instant.ofEpochMilli(now).atZone(ZoneId.of(c.zone))
            Ui.row(context, c.name, c.where + " · " + Words.hm(t.hour, t.minute, h24), Ui.text(context, "+", 22f, Fonts.body, Retro.DIM)) {
                val prefs = ChimeApp.prefs(context)
                prefs.cities = prefs.cities + c.id
                host.hideKeyboard()
                host.pop()
                host.home()?.let { h -> h.go(4, animate = false); h.refresh() }
                host.note("${c.name} added")
            }
        }
        list.addView(SettingsUi.group(context, rows), Ui.lp(bottom = (8 * d).toInt()))
        page.scroll.post { page.scroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** Your city picked ([c]), or back to the phone's time zone's: the weather asks again for it. */
    private fun choose(c: Cities.City?) {
        val prefs = ChimeApp.prefs(context)
        prefs.homeCity = c?.id ?: ""
        prefs.weatherAt = 0L
        prefs.weatherPlace = ""
        Buzz.buzz(this, Buzz.Kind.CONFIRM)
        host.hideKeyboard()
        host.pop()
        host.home()?.refresh()
        val now = System.currentTimeMillis()
        host.note(when {
            c == null -> "Back to " + Cities.here(ZoneId.systemDefault(), now).name
            Cities.sameClock(ZoneId.of(c.zone), ZoneId.systemDefault(), now) -> "Chime knows you're in ${c.name}"
            else -> "${c.name} kept for when the phone's on its time"
        })
    }
}

/**
 * A city's sky, in a circle: by day warm, the sun as high in it as it is there; at dusk or dawn the sun on
 * the edge of it, orange going to brick; by night deep teal, a crescent moon and a few stars.
 */
@SuppressLint("ViewConstructor")
class SkyDot(ctx: android.content.Context, private val c: Cities.City, private val at: Long) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val clip = android.graphics.Path()
    private val moon = android.graphics.Path()
    private val bite = android.graphics.Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(cv: android.graphics.Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        val h = Cities.sunHeight(at, c.lat, c.lon).toFloat()
        val (top, bottom) = when {
            h > 6 -> Retro.blend(Retro.MUSTARD, Retro.INK, 0.25f) to Retro.ORANGE
            h > -6 -> Retro.ORANGE to Retro.BRICK
            else -> Retro.blend(Retro.TEAL, Retro.BG, 0.55f) to Retro.blend(Retro.TEAL, Retro.BG, 0.85f)
        }
        clip.reset()
        clip.addCircle(cx, cy, r, android.graphics.Path.Direction.CW)
        cv.save()
        cv.clipPath(clip)
        p.shader = android.graphics.LinearGradient(0f, cy - r, 0f, cy + r, Retro.withAlpha(top, 0.85f), Retro.withAlpha(bottom, 0.85f), android.graphics.Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, p)
        p.shader = null
        if (h > -6) {
            // The sun: high in the circle at noon, half under its edge at sunset.
            val k = (h / 60f).coerceIn(-0.1f, 1f)
            val sy = cy + r * 0.85f - k * r * 1.2f
            p.color = Retro.withAlpha(Retro.INK, 0.25f)
            cv.drawCircle(cx, sy, r * 0.42f, p)
            p.color = Retro.blend(Retro.INK, Retro.MUSTARD, 0.25f)
            cv.drawCircle(cx, sy, r * 0.28f, p)
            // The ground.
            p.color = Retro.withAlpha(Retro.BG, 0.35f)
            cv.drawRect(cx - r, cy + r * 0.62f, cx + r, cy + r, p)
        } else {
            p.color = Retro.withAlpha(Retro.INK, 0.85f)
            moon.reset(); bite.reset()
            moon.addCircle(cx + r * 0.08f, cy - r * 0.05f, r * 0.42f, android.graphics.Path.Direction.CW)
            bite.addCircle(cx + r * 0.32f, cy - r * 0.22f, r * 0.36f, android.graphics.Path.Direction.CW)
            moon.op(bite, android.graphics.Path.Op.DIFFERENCE)
            cv.drawPath(moon, p)
            p.color = Retro.withAlpha(Retro.INK, 0.6f)
            cv.drawCircle(cx - r * 0.5f, cy - r * 0.4f, 1.3f * d, p)
            cv.drawCircle(cx + r * 0.45f, cy + r * 0.42f, 1.1f * d, p)
            cv.drawCircle(cx - r * 0.2f, cy + r * 0.55f, 1f * d, p)
        }
        cv.restore()
    }
}

/**
 * A city's day as a line, midnight to midnight there: daylight warm, night teal, now a bright dot; the
 * sunrise and sunset times at its ends when there are any.
 */
@SuppressLint("ViewConstructor")
class DayLine(ctx: android.content.Context, private val c: Cities.City, private val at: Long) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val words = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.body; fontFeatureSettings = "tnum" }
    private val rf = android.graphics.RectF()
    private val zone = ZoneId.of(c.zone)
    private val t = Instant.ofEpochMilli(at).atZone(zone)
    private val sun = Cities.sunTimes(t.toLocalDate(), c.lat, c.lon, zone)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (26 * d).toInt())

    override fun onDraw(cv: android.graphics.Canvas) {
        val l = 2 * d
        val r = width - 2 * d
        val y = 6 * d
        val hh = 6 * d
        fun x(min: Float) = l + (r - l) * (min / 1440f).coerceIn(0f, 1f)
        rf.set(l, y, r, y + hh)
        val light = sun != null || Cities.sunHeight(at, c.lat, c.lon) > 0
        p.color = Retro.withAlpha(if (sun == null && light) Retro.MUSTARD else Retro.TEAL, 0.35f)
        cv.drawRoundRect(rf, hh / 2, hh / 2, p)
        if (sun != null) {
            p.color = Retro.withAlpha(Retro.MUSTARD, 0.7f)
            rf.set(x(sun.first.toFloat()), y, x(sun.second.toFloat()), y + hh)
            cv.drawRoundRect(rf, hh / 2, hh / 2, p)
            words.textSize = 10.5f * d
            words.color = Retro.DIM
            words.textAlign = android.graphics.Paint.Align.CENTER
            val h24 = Words.h24(context)
            val rise = Words.hm(Math.floorMod(sun.first, 1440) / 60, Math.floorMod(sun.first, 60), h24)
            val set = Words.hm(Math.floorMod(sun.second, 1440) / 60, Math.floorMod(sun.second, 60), h24)
            // Each under its end of the daylight; a short day pushes them apart, and they keep inside the line.
            val rw = words.measureText(rise); val sw = words.measureText(set)
            var rx = x(sun.first.toFloat()); var sx = x(sun.second.toFloat())
            val overlap = (rx + rw / 2 + 12 * d) - (sx - sw / 2)
            if (overlap > 0) { rx -= overlap / 2; sx += overlap / 2 }
            rx = rx.coerceIn(l + rw / 2, r - rw / 2 - sw - 12 * d)
            sx = sx.coerceIn(rx + rw / 2 + 12 * d + sw / 2, r - sw / 2)
            cv.drawText(rise, rx, y + hh + 13 * d, words)
            cv.drawText(set, sx, y + hh + 13 * d, words)
        }
        val nx = x(t.hour * 60f + t.minute)
        p.color = Retro.BG
        cv.drawCircle(nx, y + hh / 2, 6.5f * d, p)
        p.color = Retro.INK
        cv.drawCircle(nx, y + hh / 2, 4.5f * d, p)
    }
}
