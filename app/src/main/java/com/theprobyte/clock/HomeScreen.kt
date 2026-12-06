package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId

/**
 * One of home's four rooms (alarms, timers, stopwatch, world clock): it fills the page's words and says
 * what the dock's big button does there.
 */
abstract class Room(val home: HomeScreen) {
    val ctx: Context get() = home.context
    val host: MainActivity get() = home.host
    val d: Float get() = home.resources.displayMetrics.density
    /** The words at the top (the room's title) and the quiet line on its right. */
    abstract val title: String
    open fun aside(): String = ""
    /** Fills [into] (low on the page, nearest the thumb last). */
    abstract fun build(into: LinearLayout)
    /** The big button in the dock. */
    open val plusGlyph: Glyphs.G get() = Glyphs.G.PLUS
    open val plusSaid: String get() = "New"
    abstract fun plus(v: View)
    /** Every second while the room is showing (only rooms with something counting need it). */
    open fun second() {}
    open val ticks: Boolean get() = false
    /** Called when the room goes (its views are let go). */
    open fun gone() {}
}

/**
 * Home, low as Notes' board: the room's title at the top to read, then what's in it nearest the thumb.
 * The dock: Settings, the four rooms as glyph pills (the tint slides to the one you're in), and the big
 * mustard button (a new alarm, a new timer, start the stopwatch, add a city).
 */
@SuppressLint("ViewConstructor")
class HomeScreen(host: MainActivity) : Screen(host) {
    private val d = resources.displayMetrics.density
    val page = Page(context, bottomAlign = true)
    private val head = Ui.hbox(context)
    private val titleView = Ui.title(context, "", 30f)
    private val aside = Ui.text(context, "", 13f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum" }
    val body = Ui.vbox(context)
    private val rooms = PillRow(context)
    private val plus: RoundButton
    private var room: Room
    private var built = false

    private val listener: () -> Unit = { if (isAttachedToWindow) refresh() }

    init {
        head.gravity = Gravity.BOTTOM
        head.setPadding((4 * d).toInt(), (28 * d).toInt(), (4 * d).toInt(), (14 * d).toInt())
        titleView.isSingleLine = true
        titleView.ellipsize = TextUtils.TruncateAt.END
        head.addView(titleView, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        head.addView(aside, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { bottomMargin = (6 * d).toInt() })
        page.content.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), (10 * d).toInt())
        page.content.addView(head, Ui.lp())
        page.content.addView(body, Ui.lp())

        val bar = Ui.hbox(context)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(RoundButton(context, Glyphs.G.GEAR) { host.push(SettingsScreen(host)) }.apply { contentDescription = "Settings" })
        val glyphs = listOf(Glyphs.G.BELL, Glyphs.G.TIMER, Glyphs.G.STOPWATCH, Glyphs.G.GLOBE)
        for ((i, g) in glyphs.withIndex()) {
            val t = GlyphPill(context, g)
            rooms.pill(t)
            Ui.pressable(t)
            t.setOnClickListener {
                if (rooms.chosen == i) return@setOnClickListener
                Buzz.buzz(it, Buzz.Kind.SOFT)
                go(i)
            }
            rooms.addView(t, LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f))
        }
        bar.addView(rooms, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = (8 * d).toInt(); rightMargin = (8 * d).toInt() })
        plus = RoundButton(context, Glyphs.G.PLUS, filled = true) { v -> room.plus(v) }
        plus.size = 62
        bar.addView(plus)
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))

        val start = ChimeApp.prefs(context).room.coerceIn(0, 3)
        room = make(start)
        rooms.choose(start, animate = false)
        plus.glyph = room.plusGlyph
        plus.contentDescription = room.plusSaid
    }

    private fun make(i: Int): Room = when (i) {
        1 -> TimersRoom(this)
        2 -> StopwatchRoom(this)
        3 -> WorldRoom(this)
        else -> AlarmsRoom(this)
    }

    /** Which room is showing (0 alarms, 1 timers, 2 stopwatch, 3 world clock). */
    val current: Int get() = rooms.chosen

    /** Goes to room [i]: the tint slides, the words change places. */
    fun go(i: Int, animate: Boolean = true) {
        if (i == rooms.chosen && built) return
        room.gone()
        ChimeApp.prefs(context).room = i
        room = make(i)
        rooms.choose(i, animate)
        plus.glyph = room.plusGlyph
        plus.contentDescription = room.plusSaid
        plus.invalidate()
        build(animate)
    }

    fun <T : Room> roomAs(): T? {
        @Suppress("UNCHECKED_CAST")
        return room as? T
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Store.listen(listener)
        Ringing.listen(listener)
        tick.run()
    }

    override fun onDetachedFromWindow() {
        Store.unlisten(listener)
        Ringing.unlisten(listener)
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onShown() {
        build(!built)
        built = true
    }

    /** Builds the room again (something changed: an alarm saved, a timer done). */
    fun refresh() = build(false)

    private fun build(animate: Boolean) {
        titleView.text = room.title
        aside.text = room.aside()
        body.removeAllViews()
        room.build(body)
        if (animate) Motion.enter((0 until body.childCount).map { body.getChildAt(it) }, step = 28L)
    }

    /** Once a second (on the second), what counts is moved on; each minute, the words. */
    private var lastMinute = -1L
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val minute = now / 60_000L
            if (built && lastMinute != -1L && minute != lastMinute) { aside.text = room.aside(); room.second(); if (!room.ticks) refreshMinute() }
            else if (room.ticks) room.second()
            lastMinute = minute
            postDelayed(this, 1000L - now % 1000L + 5L)
        }
    }

    /** A new minute: the alarms' "in 7 h 20 min" and the band move on. */
    private fun refreshMinute() {
        if (room is AlarmsRoom) build(false)
    }

    override fun onBack(): Boolean {
        if (rooms.chosen != 0) { go(0); return true }
        return false
    }
}

/** A pill in the dock's room switch: a line drawing in the words' colour (so the tint lights it as it slides). */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class GlyphPill(ctx: Context, private val g: Glyphs.G) : TextView(ctx) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        text = ""
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        post { if (contentDescription == null) contentDescription = Glyphs.said(g) }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        ink.color = currentTextColor
        ink.strokeWidth = 2f * d
        Glyphs.draw(c, g, width / 2f, height / 2f, 22 * d, ink)
    }
}

/**
 * The alarms: the next 24 hours as a band (night shaded, now on the left, each alarm a pin, timers as
 * dots, "sleep for 7 h 20 min if you go now"), then the alarms as cards two across, the next one first.
 * Tap a card to change it; hold it for Skip next, On or off and Delete (held, with undo).
 */
class AlarmsRoom(home: HomeScreen) : Room(home) {
    override val title = "Next 24 hours"
    override fun aside() = "now " + Words.clock(ctx, System.currentTimeMillis())
    override val plusSaid = "New alarm"

    override fun plus(v: View) = host.push(EditorScreen(host, null))

    override fun build(into: LinearLayout) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val alarms = Store.alarms(ctx)
        val band = Band(ctx)
        band.set(alarms, Store.timers(ctx), now, zone)
        into.addView(band, Ui.lp(bottom = (6 * d).toInt()))
        into.addView(Ui.text(ctx, sleepWords(alarms, now, zone), 13.5f, Fonts.body, Retro.DIM).apply {
            fontFeatureSettings = "tnum"
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        }, Ui.lp(bottom = (18 * d).toInt()))

        if (!Sure.allGood(ctx)) {
            into.addView(SettingsUi.card(ctx, Ui.text(ctx, "Allow", 22f, Fonts.display, Retro.INK).apply { setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt()) },
                "Alarms may not show on the screen", "Android needs to allow it: tap to see what", Retro.BRICK) {
                host.push(SettingsPageScreen(host, SettingsPage.SURE, null))
            }, Ui.lp(bottom = (14 * d).toInt()))
        }

        if (alarms.isEmpty()) {
            val mark = EmptyMark(ctx).apply { glyph = Glyphs.G.BELL }
            into.addView(mark, Ui.lp(top = (12 * d).toInt()))
            into.addView(Ui.text(ctx, "No alarms yet", 17f, Fonts.bodyMedium, Retro.INK).apply { gravity = Gravity.CENTER }, Ui.lp(top = (8 * d).toInt()))
            into.addView(Ui.text(ctx, "Tap + to set one", 14f, Fonts.body, Retro.DIM).apply { gravity = Gravity.CENTER }, Ui.lp(top = (2 * d).toInt(), bottom = (10 * d).toInt()))
            mark.breathe()
            return
        }
        val on = alarms.count { it.on }
        into.addView(Ui.label(ctx, "Alarms · " + (if (on == 0) "all off" else "$on on")).apply { setPadding((4 * d).toInt(), 0, 0, 0) }, Ui.lp(bottom = (8 * d).toInt()))
        // The next to ring first, then the rest by when they ring; those off last, by time.
        val order = alarms.sortedWith(compareBy<Alarm>({ Next.ring(it, now, zone) == null }, { Next.ring(it, now, zone) ?: 0L }, { it.hour * 60 + it.minute }))
        for (pair in order.chunked(2)) {
            val line = Ui.hbox(ctx)
            line.gravity = Gravity.TOP
            for ((k, a) in pair.withIndex()) {
                line.addView(card(a, now), LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { if (k == 0) rightMargin = (10 * d).toInt() })
            }
            if (pair.size == 1) line.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            into.addView(line, Ui.lp(bottom = (10 * d).toInt()))
        }
    }

    /** "Sleep for 7 h 20 min if you go now", or when the next one is, or that nothing rings for a day. */
    private fun sleepWords(alarms: List<Alarm>, now: Long, zone: ZoneId): String {
        val next = Next.soonest(alarms, now, zone) ?: return "No alarms are on"
        val left = next.second - now
        if (left > 24 * 3600_000L) return "Nothing rings in the next 24 hours. Next: " + Words.day(next.second, now, zone) + ", " + Words.clock(ctx, next.second)
        val hour = Instant.ofEpochMilli(now).atZone(zone).hour
        val ringHour = Instant.ofEpochMilli(next.second).atZone(zone).hour
        // In the evening, before a morning alarm, it's said as sleep.
        return if ((hour >= 19 || hour < 4) && ringHour in 3..11) "Sleep for ${Words.until(left)} if you go now"
        else "Next rings in " + Words.until(left)
    }

    private fun card(a: Alarm, now: Long): View {
        val h24 = Words.h24(ctx)
        val c = Ui.vbox(ctx)
        val next = Next.soonest(Store.alarms(ctx), now, ZoneId.systemDefault())
        val isNext = next?.first?.id == a.id
        c.background = Glass(22 * d, d, null, if (isNext) Glass.Depth.FLOAT else Glass.Depth.PANEL).apply {
            if (isNext) { glow = Retro.MUSTARD; glowX = 30 * d; glowY = 30 * d }
        }
        c.setPadding((16 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
        val top = Ui.hbox(ctx)
        top.gravity = Gravity.BOTTOM
        val time = Ui.text(ctx, Words.hm(a.hour, a.minute, h24, suffix = false), 34f, Fonts.display, if (a.on) Retro.INK else Retro.FAINT).apply {
            fontFeatureSettings = "tnum"
            isSingleLine = true
        }
        top.addView(time)
        if (!h24) top.addView(Ui.text(ctx, Words.ampm(a.hour), 12f, Fonts.bodyMedium, Retro.DIM), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply {
            leftMargin = (4 * d).toInt(); bottomMargin = (8 * d).toInt()
        })
        top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val dot = OnDot(ctx, a.on) { on -> Alarms.turn(ctx, a.id, on); if (on) said(a) }
        top.addView(dot, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
        c.addView(top)
        val name = a.name.ifEmpty { if (a.repeats) Days.words(a.days, Words.weekStart(ctx)) else "Alarm" }
        c.addView(Ui.text(ctx, name, 14f, Fonts.bodyMedium, if (a.on) Retro.INK else Retro.DIM).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }, Ui.lp(top = (2 * d).toInt()))
        val state = Alarms.state(ctx, a, now)
        val days = if (a.name.isNotEmpty()) (if (a.repeats) Days.words(a.days, Words.weekStart(ctx)) else "Once") else null
        val line = when {
            !a.on -> days ?: "Off"
            Alarms.skipping(a, now) || a.snoozedTo > now -> state
            else -> listOfNotNull(days, state.replaceFirstChar { it.lowercase() }).joinToString(" · ").replaceFirstChar { it.uppercase() }
        }
        val skipping = a.on && (Alarms.skipping(a, now) || a.snoozedTo > now)
        c.addView(Ui.text(ctx, line, 12.5f, Fonts.body, if (skipping) Retro.MUSTARD else Retro.DIM).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; fontFeatureSettings = "tnum"
        }, Ui.lp(top = (1 * d).toInt()))
        c.contentDescription = "Alarm at ${Words.hm(a.hour, a.minute, h24)}, $name, $line"
        c.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); host.push(EditorScreen(host, a.id)) }
        Hold.attach(c) { _, _ -> menu(c, a) }
        return c
    }

    private fun said(a: Alarm) {
        val at = Next.ring(Store.alarm(ctx, a.id) ?: a, System.currentTimeMillis(), ZoneId.systemDefault()) ?: return
        host.note("Rings in " + Words.until(at - System.currentTimeMillis()))
    }

    private fun menu(anchor: View, a: Alarm): Held {
        val now = System.currentTimeMillis()
        val rows = ArrayList<MenuPop.Row>()
        if (a.on && a.repeats) {
            if (Alarms.skipping(a, now)) rows.add(MenuPop.Row("Don't skip", Glyphs.G.UNDO) { Alarms.unskip(ctx, a.id); said(a) })
            else rows.add(MenuPop.Row("Skip the next one", Glyphs.G.SKIP) {
                Alarms.skipNext(ctx, a.id)
                val after = Store.alarm(ctx, a.id)?.let { Next.ring(it, now, ZoneId.systemDefault()) }
                host.undo.show("Skipped. Next: " + (after?.let { Words.day(it, now) + ", " + Words.clock(ctx, it) } ?: "none")) { Alarms.unskip(ctx, a.id) }
            })
        }
        if (a.snoozedTo > now) rows.add(MenuPop.Row("Stop the snooze", Glyphs.G.SNOOZE) {
            Store.edit(ctx, "snooze off") { l -> l.firstOrNull { it.id == a.id }?.let { it.snoozedTo = 0L; if (!it.repeats) it.on = false } }
        })
        rows.add(MenuPop.Row(if (a.on) "Turn off" else "Turn on", if (a.on) Glyphs.G.CLOSE else Glyphs.G.CHECK) {
            Alarms.turn(ctx, a.id, !a.on)
            if (!a.on) said(a)
        })
        rows.add(MenuPop.Row("Change", Glyphs.G.EDIT) { host.push(EditorScreen(host, a.id)) })
        rows.add(MenuPop.Row("Delete", Glyphs.G.TRASH, Retro.BRICK, holdMs = 600L) { delete(a.id) })
        return MenuPop(ctx, anchor, rows, host::note, beside = true).also { it.open(home) }
    }

    private fun delete(id: Long) {
        val gone = Store.remove(ctx, id) ?: return
        Buzz.buzz(home, Buzz.Kind.CONFIRM)
        host.undo.show("Alarm deleted") { Store.put(ctx, gone, "undo delete") }
    }
}

/** The mustard dot on an alarm's card: on or off, tapped. */
@SuppressLint("ViewConstructor")
class OnDot(ctx: Context, private var on: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val k = Motion.pop(if (on) 1f else 0f)

    init {
        Ui.pressable(this, 0.8f)
        contentDescription = if (on) "On" else "Off"
        setOnClickListener {
            on = !on
            contentDescription = if (on) "On" else "Off"
            Buzz.buzz(this, if (on) Buzz.Kind.TICK else Buzz.Kind.SOFT)
            k.to(if (on) 1f else 0f)
            Motion.run(this, k, { invalidate() })
            // The card is rebuilt once the dot has had its moment.
            postDelayed({ onChange(on) }, 180L)
        }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val v = k.value.coerceIn(0f, 1.2f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * d
        p.color = Retro.withAlpha(Retro.INK, 0.3f + 0.2f * (1f - v.coerceAtMost(1f)))
        c.drawCircle(cx, cy, 9 * d, p)
        if (v > 0.01f) {
            p.style = Paint.Style.FILL
            p.color = Retro.MUSTARD
            c.drawCircle(cx, cy, 9 * d * v, p)
        }
    }
}

/**
 * The next 24 hours as a band: now on the left, night shaded, each hour of the clock marked, every 6 named;
 * alarms as mustard pins (a skipped one hollow), timers ending as teal dots.
 */
@SuppressLint("ViewConstructor")
class Band(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val glass = Glass(22 * d, d)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private var now = 0L
    private var zone: ZoneId = ZoneId.systemDefault()
    private val pins = ArrayList<Pair<Long, Boolean>>()   // when, skipped
    private val dots = ArrayList<Long>()
    private var h24 = true

    init { background = glass }

    fun set(alarms: List<Alarm>, timers: List<Timer>, now: Long, zone: ZoneId) {
        this.now = now
        this.zone = zone
        h24 = Words.h24(context)
        pins.clear()
        dots.clear()
        val end = now + 24 * 3600_000L
        for ((_, t) in Next.between(alarms, now, end, zone)) pins.add(t to false)
        for (a in alarms) if (a.on && a.skip in (now + 1) until end) pins.add(a.skip to true)
        val el = android.os.SystemClock.elapsedRealtime()
        for (t in timers) if (t.running) { val at = now + (t.endsAt - el); if (at in now until end) dots.add(at) }
        contentDescription = when (pins.count { !it.second }) {
            0 -> "No alarms in the next 24 hours"
            1 -> "1 alarm in the next 24 hours"
            else -> "${pins.count { !it.second }} alarms in the next 24 hours"
        }
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (108 * d).toInt())

    private fun x(t: Long): Float {
        val left = 18 * d
        val right = width - 18 * d
        return left + (right - left) * ((t - now).toFloat() / (24 * 3600_000f))
    }

    override fun onDraw(c: Canvas) {
        if (now == 0L) return
        val top = 34 * d
        val bottom = height - 30 * d
        val left = 18 * d
        val right = width - 18 * d
        // The strip itself.
        rf.set(left, top, right, bottom)
        p.style = Paint.Style.FILL
        p.color = Retro.withAlpha(Retro.INK, 0.05f)
        c.drawRoundRect(rf, 8 * d, 8 * d, p)
        // Night: 10 PM to 6 AM, shaded deeper.
        val start = Instant.ofEpochMilli(now).atZone(zone).withMinute(0).withSecond(0).withNano(0)
        p.color = Retro.withAlpha(Retro.TEAL, 0.16f)
        for (i in 0..25) {
            val h = start.plusHours(i.toLong())
            if (h.hour >= 22 || h.hour < 6) {
                val a = x(h.toInstant().toEpochMilli()).coerceIn(left, right)
                val b = x(h.plusHours(1).toInstant().toEpochMilli()).coerceIn(left, right)
                if (b > a) c.drawRect(a, top, b, bottom, p)
            }
        }
        // Hours: a short mark each, every 6th named under the strip.
        words.textSize = 10.5f * d
        words.textAlign = Paint.Align.CENTER
        for (i in 1..24) {
            val h = start.plusHours(i.toLong())
            val hx = x(h.toInstant().toEpochMilli())
            if (hx <= left + 2 * d || hx >= right - 1 * d) continue
            val six = h.hour % 6 == 0
            p.color = Retro.withAlpha(Retro.INK, if (six) 0.28f else 0.12f)
            c.drawRect(hx - 0.5f * d, bottom - (if (six) 10 else 5) * d, hx + 0.5f * d, bottom, p)
            if (six && hx > left + 14 * d && hx < right - 14 * d) {
                words.color = Retro.DIM
                val label = if (h24) h.hour.toString().padStart(2, '0') else when (h.hour) { 0 -> "12 AM"; 12 -> "Noon"; else -> Words.hm(h.hour, 0, false).replace(":00", "") }
                c.drawText(label, hx, bottom + 16 * d, words)
            }
        }
        // Now, on the left edge.
        p.color = Retro.INK
        c.drawRect(left, top - 4 * d, left + 2 * d, bottom + 4 * d, p)
        // Timers ending.
        for (t in dots) {
            p.color = Retro.TEAL
            c.drawCircle(x(t), (top + bottom) / 2f, 5 * d, p)
        }
        // Alarms: a pin through the strip, the time over it (if it doesn't crowd the one before).
        var lastLabel = -1e9f
        words.textSize = 12f * d
        for ((t, skipped) in pins.sortedBy { it.first }) {
            val px = x(t)
            if (skipped) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.5f * d
                p.color = Retro.withAlpha(Retro.MUSTARD, 0.6f)
                c.drawLine(px, top + 4 * d, px, bottom - 4 * d, p)
                c.drawCircle(px, top - 2 * d, 5 * d, p)
                p.style = Paint.Style.FILL
                continue
            }
            p.color = Retro.MUSTARD
            c.drawRect(px - 1.2f * d, top - 2 * d, px + 1.2f * d, bottom, p)
            c.drawCircle(px, top - 2 * d, 5.5f * d, p)
            val label = Words.clock(context, t)
            val w = words.measureText(label)
            val lx = px.coerceIn(left + w / 2, right - w / 2)
            if (lx - w / 2 > lastLabel + 6 * d) {
                words.color = Retro.INK
                c.drawText(label, lx, top - 12 * d, words)
                lastLabel = lx + w / 2
            }
        }
    }
}

/** Placeholders until each room is built (they come one step at a time). */
class TimersRoom(home: HomeScreen) : Room(home) {
    override val title = "Timers"
    override fun build(into: LinearLayout) {
        into.addView(Ui.text(ctx, "Timers are on their way", 15f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
    }
    override fun plus(v: View) {}
}

class StopwatchRoom(home: HomeScreen) : Room(home) {
    override val title = "Stopwatch"
    override fun build(into: LinearLayout) {
        into.addView(Ui.text(ctx, "The stopwatch is on its way", 15f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
    }
    override fun plus(v: View) {}
}

class WorldRoom(home: HomeScreen) : Room(home) {
    override val title = "World clock"
    override fun build(into: LinearLayout) {
        into.addView(Ui.text(ctx, "The world clock is on its way", 15f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
    }
    override fun plus(v: View) {}
}
