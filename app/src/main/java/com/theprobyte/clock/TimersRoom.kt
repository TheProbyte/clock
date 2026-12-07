package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Timers. Nearest the thumb, the big dial and under it 4 lengths (5, 10, 15 and 20 minutes). Tap a length,
 * or turn the dial and tap its middle, and the timer runs on the dial itself, as the stopwatch does: tap it
 * to pause and go on. Swipe it up and it glides up into a slim glass bar over the dial (`TimerGhost`), and the
 * dial is free for the next; starting another while one is on the dial sends that one up the same way. Each
 * bar: a small ring draining round the time left with play or pause in it, its name, the time left and when
 * it ends; tap it to pause or go on, +1 at its end while it runs, a cross (delete, with undo) while it waits.
 * A timer that has rung is done with and goes by itself. Hold the dial's middle (with nothing on it) to type
 * a length; hold a timer for what it is.
 */
class TimersRoom(home: HomeScreen) : Room(home) {
    override val title = "Timers"
    private val faces = ArrayList<TimerFace>()
    private var rows: LinearLayout? = null
    private var chips: LinearLayout? = null
    private var dial: TimerDial? = null
    /** Each bar, by id, kept while the timer is: changes move it on in place. */
    private val shown = LinkedHashMap<Long, TimerRow>()
    /** Bars a timer is still gliding up into from the dial: they stay hidden until it lands. */
    private val arriving = HashSet<Long>()

    override fun aside(): String {
        val ts = Store.timers(ctx)
        val running = ts.count { it.running }
        val done = ts.count { it.ringing }
        return when {
            done > 0 -> "$done done"
            running > 0 -> "$running running"
            else -> ""
        }
    }

    override val ticks get() = Store.timers(ctx).any { it.running || it.ringing }

    override fun second() { for (f in faces) f.invalidate(); dial?.invalidate() }

    /** The keypad, for a length to the second and a name (or hold the dial's middle). */
    override fun create(v: View) {
        TimerSheet.open(host, home) { sec, label -> startOnDial(sec, label) }
    }

    override fun focus(): View? = dial

    override fun gone() { rows = null; chips = null; dial = null; shown.clear(); faces.clear(); arriving.clear() }

    /** Opens the first timer's details, as a hold would (for screenshots). */
    fun demoHold() { val row = shown.values.firstOrNull() ?: return; Store.timer(ctx, row.id)?.let { menu(row, it) } }

    /** Screenshots: the dial's timer held swiped up by [dp] (a slow swipe, half spread). */
    fun demoDrag(dp: Float) = dial?.demoDrag(dp)

    /** Screenshots: the dial turned to [m] minutes. */
    fun demoDial(m: Int) = dial?.show(m)

    /** Screenshots: the dial's timer on its way up into its bar, held [k] of the way. */
    fun demoLift(k: Float) {
        val dl = dial ?: return
        val id = Timers.onDial.takeIf { it != 0L } ?: return
        // Shown even with the phone's animations off (as the screenshots' emulator has them).
        lift(id, dl.shape(), force = true) { Timers.onDial = 0L }
        ghost?.hold(k)
    }

    private val actions = object : TimerDial.Acts {
        override fun start(sec: Int) = startOnDial(sec, "")
        override fun keypad(v: View) = create(v)
        override fun toggle(id: Long) {
            val t = Store.timer(ctx, id) ?: return
            if (t.ringing) Timers.reset(ctx, id) else Timers.toggle(ctx, id)
        }
        override fun details(v: View, id: Long) { Store.timer(ctx, id)?.let { menu(v, it) } }
        override fun sendUp(id: Long, from: TimerGhost.State) = lift(id, from) { Timers.onDial = 0L }
        override fun drag(id: Long, from: TimerGhost.State, bar: TimerGhost.State, f: Float) {
            val dl = dial ?: return
            if (!home.isAttachedToWindow) return
            val at = FloatArray(2)
            spot(dl, at, laid = false)
            val a = from.moved(at[0], at[1]); val b = bar.moved(at[0], at[1])
            var g = ghost
            if (g == null || g.id != id || g.flying) {
                g?.land()
                g = TimerGhost(ctx, id, a)
                ghost = g
                home.addView(g, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
            }
            g.follow(a, b, f)
        }
        override fun dragEnd() {
            val g = ghost ?: return
            if (!g.flying) { g.land(); ghost = null }
        }
    }

    override fun build(into: LinearLayout) {
        shown.clear(); faces.clear(); arriving.clear()
        val r = Ui.vbox(ctx)
        rows = r
        into.addView(r, Ui.lp())
        val dl = TimerDial(ctx, actions)
        dial = dl
        into.addView(dl, Ui.lp(top = (2 * d).toInt()))
        if (opening) dl.reveal()
        // 4 lengths under the dial, nearest the thumb: a tap starts one on the dial.
        val ch = Ui.hbox(ctx)
        ch.gravity = Gravity.CENTER_HORIZONTAL
        chips = ch
        for ((i, sec) in LENGTHS.withIndex()) {
            val chip = Ui.text(ctx, Words.length(sec), 13.5f, Fonts.bodyMedium, Retro.INK).apply {
                gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
                background = Lens(d)
                isSingleLine = true
                contentDescription = "Start a " + Words.length(sec) + " timer"
                Ui.pressable(this, 0.92f)
            }
            chip.setOnClickListener { Buzz.buzz(it, Buzz.Kind.CONFIRM); startOnDial(sec, "") }
            ch.addView(chip, LinearLayout.LayoutParams(Ui.WRAP, (38 * d).toInt()).apply { if (i > 0) leftMargin = (8 * d).toInt() })
        }
        into.addView(ch, Ui.lp(top = (6 * d).toInt(), bottom = (4 * d).toInt()))
        fill(false)
    }

    /** Timers changing move only the bars and the dial's timer: nothing is built again. */
    override fun update(): Boolean {
        if (rows == null) return false
        fill(true)
        return true
    }

    /** A new timer on the dial; one already there glides up into its bar first. */
    private fun startOnDial(sec: Int, label: String) {
        val dl = dial
        val old = Timers.onDial
        if (dl != null && old != 0L && Store.timer(ctx, old) != null) lift(old, dl.shape()) { Timers.start(ctx, sec, label, dial = true) }
        else { Timers.start(ctx, sec, label, dial = true); fill(true) }
    }

    private fun fill(animate: Boolean) {
        val r = rows ?: return
        val all = Store.timers(ctx).sortedBy { it.id }
        if (all.none { it.id == Timers.onDial }) Timers.onDial = 0L
        // In the order they were made, so nothing changes places as one pauses, goes on or rings.
        val timers = all.filter { it.id != Timers.onDial }
        val ids = timers.map { it.id }
        if (ids != shown.keys.toList()) {
            val moving = (0 until r.childCount).map { r.getChildAt(it) } + listOfNotNull(dial, chips)
            Motion.flip(moving) {
                // Gone ones fade where they were; new ones fade in where they land (or wait for the glass).
                for (id in shown.keys.toList()) if (id !in ids) {
                    val row = shown.remove(id) ?: continue
                    faces.remove(row.face)
                    if (animate) Motion.fadeAway(r, row) else r.removeView(row)
                }
                for ((i, t) in timers.withIndex()) {
                    if (shown.containsKey(t.id)) continue
                    val row = TimerRow(t.id)
                    shown[t.id] = row
                    faces.add(row.face)
                    r.addView(row, i.coerceAtMost(r.childCount), Ui.lp(bottom = (8 * d).toInt()))
                    if (t.id in arriving) row.alpha = 0f
                    else if (animate) { Motion.put(row, false); Motion.show(row, true, lift = 12f) }
                }
            }
        }
        for (row in shown.values) row.update(animate)
        dial?.hold(Timers.onDial, animate)
    }

    // ---------------------------------------------------------------- the dial's timer gliding up

    private var ghost: TimerGhost? = null

    /** Where [v] is on home: as drawn now, or as laid out ([laid]: its own glide aside). */
    private fun spot(v: View, out: FloatArray, laid: Boolean) {
        val a = IntArray(2); val b = IntArray(2)
        v.getLocationInWindow(a); home.getLocationInWindow(b)
        out[0] = (a[0] - b[0]) - if (laid) v.translationX else 0f
        out[1] = (a[1] - b[1]) - if (laid) v.translationY else 0f
    }

    /**
     * Timer [id] leaves the dial as glass ([from], where the dial drew it) and glides up into its bar: [change]
     * takes it off the dial (or puts the next one on), the bars make room, and the glass lands on its bar.
     */
    private fun lift(id: Long, from: TimerGhost.State, force: Boolean = false, change: () -> Unit) {
        val dl = dial
        if (dl == null || (!Motion.on && !force) || !home.isAttachedToWindow) { ghost?.land(); ghost = null; dl?.letGo(); change(); fill(true); return }
        // Swiped up by hand, the glass is already on its way (spread as far as the finger took it): it carries on.
        val g = ghost?.takeIf { it.id == id && !it.flying } ?: run {
            ghost?.land()
            val at = FloatArray(2)
            spot(dl, at, laid = false)
            TimerGhost(ctx, id, from.moved(at[0], at[1])).also { home.addView(it, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH)) }
        }
        ghost = g
        arriving.add(id)
        dl.letGo()
        change()
        fill(true)
        val row = shown[id]
        if (row == null) { arriving.remove(id); g.land(); return }
        home.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                home.viewTreeObserver.removeOnPreDrawListener(this)
                val p = FloatArray(2)
                spot(row, p, laid = true)
                g.fly(TimerGhost.bar(p[0], p[1], row.width.toFloat(), row.height.toFloat(), d)) {
                    arriving.remove(id)
                    if (ghost === g) ghost = null
                    // The real bar comes up under the glass as the glass lets go.
                    val s = Motion.gentle(row.alpha)
                    s.to(1f)
                    Motion.run(row, s, { row.alpha = it.coerceIn(0f, 1f) }, { row.alpha = 1f })
                }
                return true
            }
        })
        Buzz.buzz(home, Buzz.Kind.RISE)
    }

    /**
     * A timer in one slim glass bar: tap it to pause or go on (done: to stop); +1 at its end while it runs,
     * a cross while it waits (taps away, with undo). Hold it for what it is and what can be done.
     */
    @SuppressLint("ViewConstructor")
    inner class TimerRow(val id: Long) : LinearLayout(ctx) {
        val face = TimerFace(ctx, id)
        private val end = EndTap(ctx)
        private var ringing: Boolean? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            face.setOnClickListener {
                val t = Store.timer(ctx, id) ?: return@setOnClickListener
                Buzz.buzz(it, if (t.ringing) Buzz.Kind.CONFIRM else Buzz.Kind.TICK)
                if (t.ringing) Timers.reset(ctx, id) else Timers.toggle(ctx, id)
            }
            Hold.attach(face) { _, _ -> Store.timer(ctx, id)?.let { menu(this, it) } }
            addView(face, LayoutParams(0, Ui.WRAP, 1f))
            end.setOnClickListener {
                val t = Store.timer(ctx, id) ?: return@setOnClickListener
                Buzz.buzz(it, Buzz.Kind.TICK)
                if (end.deletes) delete(t) else { Timers.addMinute(ctx, id); face.bump() }
            }
            addView(end, LayoutParams((46 * d).toInt(), (46 * d).toInt()))
            update(false)
        }

        fun update(animate: Boolean) {
            val t = Store.timer(ctx, id) ?: return
            if (ringing != t.ringing) {
                ringing = t.ringing
                background = Glass(22 * d, d, null, if (t.ringing) Glass.Depth.FLOAT else Glass.Depth.PANEL).apply {
                    if (t.ringing) { glow = Retro.BRICK; glowX = 40 * d; glowY = 30 * d }
                }
            }
            end.set(deletes = !t.running && !t.ringing, animate = animate)
            face.invalidate()
            contentDescription = (t.label.ifEmpty { "Timer" }) + ", " + Words.length((t.total / 1000).toInt())
        }
    }

    private fun delete(t: Timer) {
        if (t.ringing) RingService.send(ctx, RingService.STOP)
        val gone = Timers.remove(ctx, t.id) ?: return
        host.undo.show("Timer deleted") { Store.editTimers(ctx, "undo delete") { it.add(gone) } }
    }

    private fun menu(anchor: View, t: Timer): Held {
        val rows = ArrayList<MenuPop.Row>()
        rows.add(MenuPop.Row("Rename", Glyphs.G.EDIT) { rename(t) })
        if (t.left != t.total || t.running) rows.add(MenuPop.Row("Reset", Glyphs.G.RESTORE) { Timers.reset(ctx, t.id) })
        rows.add(MenuPop.Row("Delete", Glyphs.G.TRASH, Retro.BRICK, gap = true) { delete(t) })
        val el = SystemClock.elapsedRealtime()
        val left = t.remaining(el).coerceAtLeast(0L)
        val total = (t.total / 1000).toInt()
        val sub = when {
            t.ringing -> "Done"
            t.running -> "Ends at " + Words.clock(ctx, System.currentTimeMillis() + left)
            left == t.total -> "Ready to start"
            else -> "Paused with ${Words.span(left)} to go"
        }
        val facts = listOf(
            Words.span(left) to "Left",
            Words.length(total) to "Set for",
            "${((1f - left.toFloat() / t.total.coerceAtLeast(1L)) * 100).toInt()}%" to "Gone by",
            Sounds.nameOf(ChimeApp.prefs(ctx).timerSound, ChimeApp.prefs(ctx).timerSoundName) to "Rings with",
        )
        val header = Facts.view(ctx, t.label.ifEmpty { Words.length(total) + " timer" }, sub, facts, if (t.ringing) Retro.BRICK else Retro.MUSTARD)
        return MenuPop(ctx, anchor, rows, host::note, beside = true, header = header).also { it.open(home) }
    }

    private fun rename(t: Timer) {
        val s = Sheet(ctx)
        s.body.addView(Ui.title(ctx, "Name", 24f), Ui.lp(bottom = (12 * d).toInt()))
        val input = Ui.input(ctx, "Pasta, tea, the oven…")
        input.setText(t.label)
        input.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        val done = { Timers.rename(ctx, t.id, input.text.toString().trim()); host.hideKeyboard(); s.close() }
        input.setOnEditorActionListener { _, _, _ -> done(); true }
        s.body.addView(Ui.pill(ctx, null, input), Ui.lp(bottom = (12 * d).toInt()))
        s.body.addView(Ui.button(ctx, "Save", filled = true) { done() }, LinearLayout.LayoutParams(Ui.MATCH, (52 * d).toInt()))
        home.addView(s, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        s.open()
        input.postDelayed({ input.requestFocus(); input.setSelection(input.text.length); host.showKeyboard(input) }, 250)
    }

    private companion object {
        /** The lengths under the dial: 5, 10, 15 and 20 minutes. */
        val LENGTHS = listOf(300, 600, 900, 1200)
    }
}

/**
 * A timer in its row: a small ring draining round as its time goes (brick in the last 10 seconds and once
 * done) with play or pause in it, its name and when it ends, and the time left. Drawn again each second
 * while it runs.
 */
@SuppressLint("ViewConstructor")
class TimerFace(ctx: Context, private val id: Long) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum"; textAlign = Paint.Align.RIGHT }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.body; fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private val clock = Motion.Clock()
    /** The ring's share left, gliding from one second to the next rather than stepping. */
    private val share = Motion.text(-1f)
    /** 1 while it runs (pause shows), 0 while it waits (play shows): the two cross through each other. */
    private val runs = Motion.pop(-1f)
    /** 1 once done: the ring and words turn brick and breathe. */
    private val done = Motion.text(-1f)
    /** A minute added: the time swells a little and settles. */
    private val swell = Motion.hover(0f)
    private var moving = false
    private var shownWords = ""
    private var wordChars = CharArray(0)
    private val cells = Cells()
    private var shownUnder = ""
    private var wordsFor = Long.MIN_VALUE
    private var underFor = Long.MIN_VALUE

    init {
        isClickable = true
        Ui.pressable(this, 0.98f)
    }

    /** +1: the time swells as the minute lands. */
    fun bump() {
        if (!Motion.on) return
        swell.snap(0f, 9f)
        swell.to(0f)
        go()
    }

    private fun go() { if (!moving) { moving = true; clock.rest() }; postInvalidateOnAnimation() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (54 * d).toInt())

    override fun onDraw(c: Canvas) {
        val t = Store.timer(context, id) ?: return
        val el = SystemClock.elapsedRealtime()
        val left = t.remaining(el).coerceAtLeast(0L)
        val k = if (t.total > 0) (left.toFloat() / t.total).coerceIn(0f, 1f) else 0f
        // Where each part is heading; the first draw lands at once.
        val wantRuns = if (t.running) 1f else 0f
        val wantDone = if (t.ringing) 1f else 0f
        if (share.value < 0f || !Motion.on) share.snap(k) else if (share.target != k) { share.to(k); go() }
        if (runs.value < 0f || !Motion.on) runs.snap(wantRuns) else if (runs.target != wantRuns) { runs.to(wantRuns); go() }
        if (done.value < 0f || !Motion.on) done.snap(wantDone) else if (done.target != wantDone) { done.to(wantDone); go() }
        if (moving) {
            val dt = clock.dt()
            val now = clock.nowMs
            var still = share.step(dt, now)
            still = runs.step(dt, now) or still
            still = done.step(dt, now) or still
            still = swell.step(dt, now) or still
            if (still) postInvalidateOnAnimation() else moving = false
        }
        val kd = done.value.coerceIn(0f, 1f)
        val kr = runs.value
        val r = 19 * d
        val cx = r + 4 * d
        val cy = height / 2f
        ring.strokeWidth = 3.5f * d
        ring.color = Retro.withAlpha(Retro.INK, 0.08f)
        c.drawCircle(cx, cy, r, ring)
        val urgent = t.running && left < 10_000L
        val warm = Retro.blend(Retro.withAlpha(Retro.MUSTARD, 0.55f), Retro.MUSTARD, kr.coerceIn(0f, 1f))
        ring.color = Retro.blend(if (urgent) Retro.BRICK else warm, Retro.BRICK, kd)
        rf.set(cx - r, cy - r, cx + r, cy + r)
        // Done, the ring fills back round as it turns brick.
        val sweep = share.value + (1f - share.value) * kd
        c.drawArc(rf, -90f, -360f * sweep.coerceIn(0f, 1f), false, ring)
        // Play and pause pass through each other: one shrinks and fades as the other grows in.
        ink.strokeWidth = 1.8f * d
        val base = Retro.withAlpha(Retro.INK, 0.8f)
        val gk = (1f - kd)
        drawGlyph(c, Glyphs.G.PAUSE, cx, cy, kr.coerceIn(0f, 1.2f) * gk, base)
        drawGlyph(c, Glyphs.G.PLAY, cx, cy, (1f - kr).coerceIn(0f, 1.2f) * gk, base)
        drawGlyph(c, Glyphs.G.CLOSE, cx, cy, kd, Retro.BRICK)
        // The time left, at the right (made into words once per second, not per frame).
        val sec = if (t.ringing) -1L else (left + 999) / 1000
        if (sec != wordsFor) { wordsFor = sec; shownWords = if (t.ringing) "Done" else Words.span(left); wordChars = shownWords.toCharArray() }
        big.typeface = Fonts.display
        big.textSize = 26 * d
        big.color = Retro.blend(if (t.running) Retro.INK else Retro.withAlpha(Retro.INK, 0.6f), Retro.BRICK, kd)
        val sw = 1f + 0.06f * swell.value
        val bx = width - 6 * d
        if (sw != 1f) { c.save(); c.scale(sw, sw, bx, cy) }
        // Digits in even cells, so the time doesn't wobble as it counts.
        big.textAlign = Paint.Align.LEFT
        val ww = cells.width(big, wordChars, wordChars.size)
        cells.draw(c, big, wordChars, wordChars.size, bx - ww, cy + 9 * d)
        if (sw != 1f) c.restore()
        val room = width - 6 * d - ww - 12 * d
        // Its name, and when it ends, at the left.
        val x = cx + r + 12 * d
        small.textSize = 14 * d
        small.typeface = Fonts.bodyMedium
        small.color = Retro.INK
        val name = t.label.ifEmpty { Words.length((t.total / 1000).toInt()) }
        c.drawText(fit(name, room - x), x, cy - 2 * d, small)
        small.textSize = 12 * d
        small.typeface = Fonts.body
        small.color = Retro.DIM
        val endsMin = if (t.running) (System.currentTimeMillis() + left) / 60_000 else -2L - (if (t.ringing) 1 else if (left == t.total) 2 else 3)
        if (endsMin != underFor) {
            underFor = endsMin
            shownUnder = when {
                t.ringing -> "Tap to stop"
                t.running -> "Ends " + Words.clock(context, System.currentTimeMillis() + left)
                left == t.total -> "Ready"
                else -> "Paused"
            }
        }
        c.drawText(fit(shownUnder, room - x), x, cy + 15 * d, small)
    }

    private fun drawGlyph(c: Canvas, g: Glyphs.G, x: Float, y: Float, k: Float, color: Int) {
        if (k <= 0.01f) return
        ink.color = Retro.withAlpha(color, k.coerceAtMost(1f))
        c.save()
        val s = 0.6f + 0.4f * k
        c.scale(s, s, x, y)
        Glyphs.draw(c, g, x, y, 15 * d, ink)
        c.restore()
    }

    private fun fit(s: String, w: Float): String {
        if (small.measureText(s) <= w || s.length < 2) return s
        var n = s.length
        while (n > 1 && small.measureText(s, 0, n) + small.measureText("…") > w) n--
        return s.substring(0, n) + "…"
    }
}

/** A timer bar's quiet end: +1 while it runs, a cross (delete) while it waits; the two turn into each other. */
@SuppressLint("ViewConstructor")
class EndTap(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val k = Motion.pop(-1f)
    private val clock = Motion.Clock()
    var deletes = false
        private set

    init {
        isClickable = true
        background = Lens(d)
        Ui.pressable(this, 0.9f)
    }

    fun set(deletes: Boolean, animate: Boolean) {
        this.deletes = deletes
        contentDescription = if (deletes) "Delete" else "Add a minute"
        val want = if (deletes) 1f else 0f
        if (!animate || !Motion.on || k.value < 0f) { k.snap(want); invalidate(); return }
        if (k.target == want) return
        k.to(want)
        clock.rest()
        postInvalidateOnAnimation()
    }

    override fun onDraw(c: Canvas) {
        val dt = clock.dt()
        val now = clock.nowMs
        if (k.step(dt, now)) postInvalidateOnAnimation()
        val cx = width / 2f
        val cy = height / 2f
        val kv = k.value
        // +1 turns away as the cross turns in.
        val plus = (1f - kv).coerceIn(0f, 1f)
        if (plus > 0.01f) {
            ink.textSize = 15 * d
            ink.color = Retro.withAlpha(Retro.INK, 0.75f * plus)
            c.save(); c.rotate(-90f * kv, cx, cy); c.scale(0.7f + 0.3f * plus, 0.7f + 0.3f * plus, cx, cy)
            c.drawText("+1", cx, cy + 5 * d, ink)
            c.restore()
        }
        val back = kv.coerceIn(0f, 1f)
        if (back > 0.01f) {
            line.color = Retro.withAlpha(Retro.INK, 0.75f * back)
            line.strokeWidth = 1.7f * d
            c.save(); c.rotate(90f * (1f - kv), cx, cy)
            Glyphs.draw(c, Glyphs.G.CLOSE, cx, cy, 16 * d * (0.7f + 0.3f * back), line)
            c.restore()
        }
    }
}

/**
 * The big dial, near the thumb. With nothing on it, it sets a new timer: put a thumb on the ring and turn it
 * (once round is an hour, round again adds hours, up to 12), landing on a whole minute with a tick for each;
 * flicked, it spins on and slows. Tap the middle to start it there; hold the middle for the keypad.
 * With a timer on it ([hold]), it is that timer, as the stopwatch's face is: the ring drains round as the time
 * goes, its ticks going out, a dot at its end; the time big in the middle. Tap to pause or go on (done: to
 * stop), hold for what it is, swipe it up to send it into a bar (`Acts.sendUp`). The two fade into each
 * other; a new timer's ring winds up round as it starts.
 */
@SuppressLint("ViewConstructor")
class TimerDial(ctx: Context, private val acts: Acts) : View(ctx) {
    interface Acts {
        fun start(sec: Int)
        fun keypad(v: View)
        fun toggle(id: Long)
        fun details(v: View, id: Long)
        fun sendUp(id: Long, from: TimerGhost.State)
        /** Being swiped up: the glass [f] of the way from the dial's disc ([from]) to a bar ([bar]), at the finger. */
        fun drag(id: Long, from: TimerGhost.State, bar: TimerGhost.State, f: Float)
        /** Let go short: it has come back down into the dial. */
        fun dragEnd()
    }

    private val d = resources.displayMetrics.density
    /** Minutes, as a float while it turns (0 to 720). */
    private var at = 0f
    private val most = 720f
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private val clock = Motion.Clock()
    private var shadedFor = 0f

    private var gripped = false
    /** On the ring (or on a timer), but not yet known: turning it, swiping it up, or swiping past it to the next room. */
    private var deciding = false
    private var tapping = false
    private val holdMiddle = Runnable {
        if (!tapping) return@Runnable
        tapping = false
        press.to(0f); animateNow()
        Buzz.buzz(this, Buzz.Kind.LONG)
        if (showing != 0L) acts.details(this, showing) else acts.keypad(this)
    }
    private var downX = 0f
    private var downY = 0f
    private var lastAngle = 0f
    private var lastT = 0L
    private var v = 0f
    private var spinning = false
    private val land = Motion.settle()
    private var landing = false
    private val press = Motion.press()
    private var lastWhole = 0
    private var buzzedAt = 0L
    /** 0 → 1 as the ticks come in round the ring, arriving. */
    private val round = Motion.Glide(1400f)

    /** The timer on the dial (0: none), and how much it shows (0: setting, 1: the timer). */
    var showing = 0L
        private set
    private val mode = Motion.gentle(0f)
    /** A new timer's ring winding up round, 0 → 1. */
    private val wind = Motion.gentle(1f)
    /** Its share left, gliding from one second to the next. */
    private val share = Motion.text(-1f)
    /** Swiped up: how far (px, 0 or less), and springing back if let go short. */
    private var liftY = 0f
    private var lifting = false
    private val liftBack = Motion.sheet(0f)
    private var liftingBack = false
    private var liftV = 0f
    /** The timer as last drawn: it fades out from there when it's done and goes. */
    private var lastSeen: Timer? = null
    private val tcells = Cells()
    private var tchars = CharArray(0)
    private var tfor = Long.MIN_VALUE

    fun reveal() {
        if (!Motion.on) return
        round.start(120L); clock.rest(); postInvalidateOnAnimation()
    }

    init {
        isClickable = true
        contentDescription = said()
    }

    /** Screenshots: the dial set to [m] minutes. */
    fun show(m: Int) { at = m.toFloat(); lastWhole = m; contentDescription = said(); invalidate() }

    /** Screenshots: its timer held swiped up by [dp], as a finger would hold it. */
    fun demoDrag(dp: Float) { lifting = true; liftY = -dp * d; follow(); invalidate() }

    /** Its timer has gone up as glass: the dial lets it go at once (the glass carries it), no fading copy. */
    fun letGo() { lastSeen = null; liftY = 0f; lifting = false; liftingBack = false; invalidate() }

    /** Timer [id] on the dial (0: none, it sets a new one). */
    fun hold(id: Long, animate: Boolean) {
        if (id == showing) return
        if (lifting || liftingBack) acts.dragEnd()
        val was = showing
        showing = id
        share.snap(-1f)
        tfor = Long.MIN_VALUE
        lifting = false; liftingBack = false; liftY = 0f
        if (id != 0L) { at = 0f; lastWhole = 0; spinning = false; landing = false }
        val on = Motion.on && animate && isAttachedToWindow
        if (id != 0L && on) { wind.snap(0f); wind.to(1f) } else wind.snap(1f)
        val want = if (id != 0L) 1f else 0f
        if (on) mode.to(want) else mode.snap(want)
        if (was == 0L && id != 0L && !on) mode.snap(1f)
        contentDescription = said()
        animateNow()
    }

    private val minutes get() = Math.round(at).coerceIn(0, most.toInt())
    private fun said(): String {
        if (showing != 0L) {
            val t = Store.timer(context, showing)
            return (t?.label?.ifEmpty { null } ?: "Timer") + " on the dial. Tap to pause or go on, swipe up to keep it above"
        }
        return if (minutes == 0) "Timer dial. Turn the ring to set a length" else "Timer dial, ${Words.length(minutes * 60)}. Tap the middle to start, hold it to type a time"
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, minOf(width, (300 * d).toInt()))
    }

    private val cx get() = width / 2f
    private val cy get() = height / 2f
    private val outer get() = minOf(width, height) / 2f - 14 * d
    private val inner get() = outer - 34 * d
    private val textSize get() = (inner * 0.42f).coerceAtMost(58 * d)

    /** How far a swipe up has spread the timer into its bar: 0 resting, 1 a bar (eased, so it starts and ends softly). */
    private fun spread(): Float {
        val x = (-liftY / (150 * d)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** The timer as the dial draws it, in the dial's own place (its disc, ring and time), moved [dy] up or down. */
    fun shape(dy: Float = 0f): TimerGhost.State {
        val y = cy + dy
        return TimerGhost.State(cx - inner, y - inner, cx + inner, y + inner, inner, cx, y, outer - 17 * d, 6 * d,
            cx, 0.5f, y + textSize * 0.3f, textSize, 0f, cx)
    }

    /** The glass as it follows a swipe up: spread [spread] of the way into a bar, its middle at the finger. */
    private fun follow() {
        if (showing == 0L) return
        val y = liftY
        acts.drag(showing, shape(y), TimerGhost.bar(0f, cy + y - 32 * d, width.toFloat(), 64 * d, d), spread())
    }

    private fun angleOf(x: Float, y: Float) = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()

    private fun animateNow() { clock.rest(); postInvalidateOnAnimation() }

    /** The knob, where the minutes are set: a thumb on it turns the dial whichever way it moves. */
    private fun onKnob(x: Float, y: Float): Boolean {
        val part = at - (at / 60f).toInt() * 60
        val ka = Math.toRadians(part * 6.0 - 90.0)
        val tr = outer - 17 * d
        return hypot(x - (cx + cos(ka).toFloat() * tr), y - (cy + sin(ka).toFloat() * tr)) < 34 * d
    }

    /**
     * Setting: the ring turns under a thumb going round it; a thumb going sideways across it (anywhere but the
     * knob) is swiping to the next room, and is let go to home. The middle: tap to start, hold for the keypad.
     * A timer on it: tap, hold, swipe up; sideways is home's.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (showing != 0L) return timerTouch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = hypot(e.x - cx, e.y - cy)
                if (r > outer + 22 * d) return false
                downX = e.x; downY = e.y
                spinning = false; landing = false; v = 0f
                gripped = false
                deciding = r > inner - 12 * d
                tapping = !deciding
                lastAngle = angleOf(e.x, e.y)
                lastT = System.nanoTime()
                if (deciding) {
                    // Held until it's clear which way the thumb goes; then home may have it back.
                    parent?.requestDisallowInterceptTouchEvent(true)
                    if (onKnob(e.x, e.y)) { deciding = false; gripped = true }
                }
                if (tapping) { press.to(1f); animateNow(); postDelayed(holdMiddle, Motion.HOLD_MS) }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (tapping && hypot(dx, dy) > 12 * d) { tapping = false; removeCallbacks(holdMiddle); press.to(0f); animateNow() }
                if (deciding) {
                    if (hypot(dx, dy) < 8 * d) return true
                    deciding = false
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) {
                        // Sideways: a swipe between rooms, not a turn.
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return true
                    }
                    gripped = true
                    lastAngle = angleOf(e.x, e.y)
                    lastT = System.nanoTime()
                    invalidate()
                    return true
                }
                if (!gripped) return true
                val a = angleOf(e.x, e.y)
                var da = a - lastAngle
                if (da > 180f) da -= 360f
                if (da < -180f) da += 360f
                lastAngle = a
                val dm = da / 6f
                at = (at + dm).coerceIn(0f, most)
                val t = System.nanoTime()
                val dt = ((t - lastT) / 1e9f).coerceAtLeast(0.004f)
                lastT = t
                v = v * 0.6f + (dm / dt) * 0.4f
                moved()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                removeCallbacks(holdMiddle)
                deciding = false
                if (tapping) {
                    tapping = false
                    press.to(0f)
                    if (e.actionMasked == MotionEvent.ACTION_UP) tapped()
                    animateNow()
                    return true
                }
                if (!gripped) { if (at != Math.round(at).toFloat()) settle(false); return true }
                gripped = false
                if (kotlin.math.abs(v) > 40f && at > 0f && at < most) { spinning = true; animateNow() } else settle(false)
                invalidate()
            }
        }
        return true
    }

    private fun timerTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hypot(e.x - cx, e.y - cy) > outer + 22 * d) return false
                downX = e.x; downY = e.y
                deciding = true; tapping = true; lifting = false
                liftingBack = false; liftY = 0f; liftV = 0f
                lastT = System.nanoTime()
                parent?.requestDisallowInterceptTouchEvent(true)
                press.to(1f); animateNow()
                postDelayed(holdMiddle, Motion.HOLD_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (tapping && hypot(dx, dy) > 10 * d) { tapping = false; removeCallbacks(holdMiddle); press.to(0f); animateNow() }
                if (deciding) {
                    if (hypot(dx, dy) < 10 * d) return true
                    deciding = false
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f || dy > 0f) {
                        // Sideways is a swipe between rooms; down is nothing.
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return true
                    }
                    lifting = true
                    Buzz.buzz(this, Buzz.Kind.SOFT)
                }
                if (lifting) {
                    val t = System.nanoTime()
                    val dt = ((t - lastT) / 1e9f).coerceAtLeast(0.004f)
                    lastT = t
                    // Up with the finger; down past where it rests only a little.
                    val y = if (dy < 0f) dy else dy * 0.2f
                    liftV = liftV * 0.6f + ((y - liftY) / dt) * 0.4f
                    liftY = y.coerceAtMost(0f)
                    follow()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                removeCallbacks(holdMiddle)
                deciding = false
                if (tapping) {
                    tapping = false
                    press.to(0f)
                    if (e.actionMasked == MotionEvent.ACTION_UP) { Buzz.buzz(this, Buzz.Kind.TICK); acts.toggle(showing) }
                    animateNow()
                    return true
                }
                if (lifting) {
                    lifting = false
                    if (e.actionMasked == MotionEvent.ACTION_UP && (liftY < -64 * d || liftV < -900 * d)) {
                        val from = shape(liftY)
                        acts.sendUp(showing, from)
                    } else {
                        liftBack.snap(liftY, liftV)
                        liftBack.to(0f)
                        liftingBack = true
                        animateNow()
                    }
                }
            }
        }
        return true
    }

    private fun tapped() {
        val m = minutes
        if (m <= 0) {
            Buzz.buzz(this, Buzz.Kind.REJECT)
            Ui.shake(this)
            return
        }
        Buzz.buzz(this, Buzz.Kind.CONFIRM)
        spinning = false; landing = false
        acts.start(m * 60)
    }

    private fun settle(fromSpin: Boolean) {
        spinning = false
        v = 0f
        val step = if (fromSpin) 5 else 1
        val goal = (Math.round(at / step) * step.toFloat()).coerceIn(0f, most)
        land.snap(at)
        land.to(goal)
        landing = true
        animateNow()
    }

    private fun moved() {
        val whole = minutes
        if (whole != lastWhole) {
            lastWhole = whole
            val now = System.currentTimeMillis()
            if (now - buzzedAt > 28L) { Buzz.buzz(this, Buzz.Kind.TICK); buzzedAt = now }
            contentDescription = said()
        }
    }

    override fun onDraw(c: Canvas) {
        var moving = false
        val dt = clock.dt()
        val nowMs = clock.nowMs
        if (spinning) {
            at = (at + v * dt).coerceIn(0f, most)
            v *= Math.pow(0.12, dt.toDouble()).toFloat()
            moved()
            if (kotlin.math.abs(v) < 30f || at <= 0f || at >= most) settle(true)
            moving = true
        }
        if (landing) {
            val still = !land.step(dt, nowMs)
            at = land.value
            moved()
            if (still) { landing = false; at = land.target; moved() } else moving = true
        }
        if (liftingBack) {
            if (liftBack.step(dt, nowMs)) moving = true else liftingBack = false
            liftY = liftBack.value.coerceAtMost(0f)
            if (liftingBack && liftY < -0.5f) follow() else { liftY = 0f; liftingBack = false; acts.dragEnd() }
        }
        if (press.step(dt, nowMs)) moving = true
        if (mode.step(dt, nowMs)) moving = true
        if (wind.step(dt, nowMs)) moving = true
        if (round.step(dt)) moving = true
        val rv = round.value
        val m1 = mode.value.coerceIn(0f, 1f)
        val m0 = 1f - m1
        val t = (if (showing != 0L) Store.timer(context, showing) else null)?.also { lastSeen = it }
            ?: if (m1 > 0.01f) lastSeen else null

        val o = outer
        val tr = o - 17 * d
        // The glass disc in the middle (pressed in a little when you tap it), and the track round it.
        if (shadedFor != o) {
            shadedFor = o
            disc.shader = android.graphics.LinearGradient(0f, cy - inner, 0f, cy + inner, Retro.withAlpha(Retro.INK, 0.075f), Retro.withAlpha(Retro.INK, 0.025f), android.graphics.Shader.TileMode.CLAMP)
            rim.shader = android.graphics.LinearGradient(0f, cy - inner, 0f, cy + inner, Retro.withAlpha(Retro.INK, 0.22f), Retro.withAlpha(Retro.INK, 0f), android.graphics.Shader.TileMode.CLAMP)
        }
        // Swiped up, the timer is the glass following the finger (`TimerGhost`): the dial stays, bare, under it.
        val lifted = (lifting || liftingBack) && liftY < -0.5f && t != null
        val pk = press.value.coerceIn(0f, 1.2f)
        val ir = inner * (1f - 0.04f * pk)
        c.drawCircle(cx, cy, ir, disc)
        rim.strokeWidth = 1.2f * d
        c.drawCircle(cx, cy, ir, rim)
        ring.strokeWidth = 26 * d
        ring.color = Retro.withAlpha(Retro.INK, if (gripped) 0.08f else 0.045f)
        c.drawCircle(cx, cy, tr, ring)

        // The timer's share left (gliding between seconds), its ring winding up round as it starts.
        val el = SystemClock.elapsedRealtime()
        val left = t?.remaining(el)?.coerceAtLeast(0L) ?: 0L
        val k = if (t != null && t.total > 0) (left.toFloat() / t.total).coerceIn(0f, 1f) else 0f
        if (t != null) {
            if (share.value < 0f || !Motion.on) share.snap(k) else if (share.target != k) share.to(k)
            if (share.step(dt, nowMs)) moving = true
        }
        val sk = share.value.coerceIn(0f, 1f) * wind.value.coerceIn(0f, 1f)
        val done = t?.ringing == true
        val urgent = t != null && t.running && left < 10_000L
        val tone = if (done || urgent) Retro.BRICK else Retro.MUSTARD
        val runK = if (t?.running == true || done) 1f else 0.6f

        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90.0)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val long = i % 5 == 0
            val unlit = Retro.withAlpha(Retro.INK, (if (long) 0.34f else 0.14f))
            // A timer's ticks are lit for the time it has left, going out as it goes (round the same way as its bar's ring).
            val lit = !lifted && m1 > 0f && sk > 0f && (i == 0 || i > (1f - sk) * 60f)
            tick.color = if (lit) Retro.blend(unlit, Retro.withAlpha(tone, (if (long) 0.95f else 0.7f) * runK), m1) else unlit
            if (rv < 1f) tick.color = Retro.withAlpha(tick.color, Ticks.arrive(rv, i))
            tick.strokeWidth = (if (long) 2f else 1.4f) * d
            val r1 = tr - (if (long) 7 else 4) * d
            val r2 = tr + (if (long) 7 else 4) * d
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r2, cy + sa * r2, tick)
        }
        rf.set(cx - tr, cy - tr, cx + tr, cy + tr)

        // Setting: how far it's turned (whole hours as a full faint ring, the minutes over it), the knob, the length.
        if (m0 > 0.01f && !lifted) {
            val m = at.coerceIn(0f, most)
            val hours = (m / 60f).toInt()
            val part = m - hours * 60
            ring.strokeWidth = 6 * d
            if (hours > 0) {
                ring.color = Retro.withAlpha(Retro.MUSTARD, 0.3f * m0)
                c.drawCircle(cx, cy, tr, ring)
            }
            if (part > 0.05f) {
                ring.color = Retro.withAlpha(Retro.MUSTARD, 0.85f * m0 * (part / 2f).coerceAtMost(1f).coerceAtLeast(if (hours > 0) 1f else 0f))
                c.drawArc(rf, -90f, part * 6f, false, ring)
            }
            val ka = Math.toRadians(part * 6.0 - 90.0)
            val kx = cx + cos(ka).toFloat() * tr
            val ky = cy + sin(ka).toFloat() * tr
            glow.color = Retro.withAlpha(Retro.MUSTARD, (if (gripped) 0.24f else 0.14f) * m0)
            c.drawCircle(kx, ky, (if (gripped) 22 else 18) * d, glow)
            knob.color = Retro.withAlpha(if (m > 0.05f) Retro.MUSTARD else Retro.withAlpha(Retro.MUSTARD, 0.6f), m0)
            c.drawCircle(kx, ky, (if (gripped) 12 else 10) * d, knob)
            val whole = minutes
            val words = if (whole == 0) "0:00" else Words.span(whole * 60_000L)
            big.typeface = Fonts.display
            big.color = Retro.withAlpha(if (whole == 0) Retro.withAlpha(Retro.INK, 0.45f) else Retro.INK, m0)
            big.textSize = (ir * 0.42f).coerceAtMost(58 * d)
            c.drawText(words, cx, cy + big.textSize * 0.3f, big)
            small.textSize = 13 * d
            small.color = Retro.withAlpha(if (whole == 0) Retro.DIM else Retro.MUSTARD, m0)
            c.drawText(if (whole == 0) "Turn it, or hold to type" else "Tap to start", cx, cy + big.textSize * 0.3f + 26 * d, small)
        }

        // A timer: its ring draining round, a dot at its end, the time left big, and what a tap does.
        if (t != null && m1 > 0.01f && !lifted) {
            ring.strokeWidth = 6 * d
            ring.color = Retro.withAlpha(tone, 0.85f * m1 * runK)
            if (sk > 0.001f) c.drawArc(rf, -90f, -360f * sk, false, ring)
            val ea = Math.toRadians(-360.0 * sk - 90.0)
            val ex = cx + cos(ea).toFloat() * tr
            val ey = cy + sin(ea).toFloat() * tr
            glow.color = Retro.withAlpha(tone, 0.16f * m1)
            c.drawCircle(ex, ey, 16 * d, glow)
            knob.color = Retro.withAlpha(tone, m1)
            c.drawCircle(ex, ey, 7 * d, knob)
            // The time left (written into kept letters once a second, in even cells so it never wobbles).
            val sec = if (done) -1L else (left + 999) / 1000
            if (sec != tfor) { tfor = sec; tchars = (if (done) "Done" else Words.span(left)).toCharArray() }
            big.typeface = Fonts.display
            big.textSize = textSize
            big.color = Retro.withAlpha(if (done) Retro.BRICK else if (t.running) Retro.INK else Retro.withAlpha(Retro.INK, 0.6f), m1)
            big.textAlign = Paint.Align.LEFT
            val w = tcells.width(big, tchars, tchars.size)
            tcells.draw(c, big, tchars, tchars.size, cx - w / 2f, cy + textSize * 0.3f)
            big.textAlign = Paint.Align.CENTER
            small.textSize = 13 * d
            if (t.label.isNotEmpty()) {
                small.color = Retro.withAlpha(Retro.DIM, m1)
                c.drawText(t.label, cx, cy - textSize * 0.62f, small)
            }
            small.color = Retro.withAlpha(if (done) Retro.BRICK else Retro.MUSTARD, m1)
            c.drawText(when { done -> "Done · tap to stop"; t.running -> "Tap to pause"; else -> "Paused · tap to go on" }, cx, cy + textSize * 0.3f + 26 * d, small)
            // A small mark at the top of the glass: it goes up.
            if (!lifted) {
                tick.strokeWidth = 1.8f * d
                tick.color = Retro.withAlpha(Retro.INK, 0.28f * m1)
                val my = cy - ir + 16 * d
                c.drawLine(cx - 7 * d, my + 4 * d, cx, my, tick)
                c.drawLine(cx, my, cx + 7 * d, my + 4 * d, tick)
            }
        }
        if ((moving || t?.running == true && share.value != share.target) && isShown) postInvalidateOnAnimation() else clock.rest()
    }
}

/**
 * The dial's timer as glass on its way up into its bar (frosted, as every panel): the dial's disc with its ring
 * and time, spreading into the bar, the ring shrinking to the bar's small one and the time sliding to the bar's
 * right, its name and when it ends coming in. Swiped up by hand it follows the finger, spread as far as the
 * finger has taken it ([follow]); let go, it carries on from there into the real bar ([fly]), which shows under
 * it as it lands, and it goes.
 */
@SuppressLint("ViewConstructor")
class TimerGhost(ctx: Context, val id: Long, start: State) : View(ctx) {
    /**
     * One moment of it: the glass box and its corners, the ring, the time (at [textX], [textAnchor] of its width
     * left of there: ½ centred on the dial, 1 to the bar's right) and how far its name and end time are in.
     */
    class State(val l: Float, val t: Float, val r: Float, val b: Float, val radius: Float,
                val ringX: Float, val ringY: Float, val ringR: Float, val ringW: Float,
                val textX: Float, val textAnchor: Float, val textBase: Float, val textSize: Float,
                val words: Float, val wordsX: Float) {
        fun moved(dx: Float, dy: Float) = State(l + dx, t + dy, r + dx, b + dy, radius, ringX + dx, ringY + dy, ringR, ringW,
            textX + dx, textAnchor, textBase + dy, textSize, words, wordsX + dx)

        companion object {
            private fun m(a: Float, b: Float, f: Float) = a + (b - a) * f
            /** The ring gets there sooner than the glass, so it's never bigger than the glass spreading round it. */
            fun lerp(a: State, b: State, f: Float): State {
                val g = 1f - (1f - f.coerceIn(0f, 1f)).let { it * it }
                return State(m(a.l, b.l, f), m(a.t, b.t, f), m(a.r, b.r, f), m(a.b, b.b, f), m(a.radius, b.radius, f),
                m(a.ringX, b.ringX, g), m(a.ringY, b.ringY, f), m(a.ringR, b.ringR, g), m(a.ringW, b.ringW, g),
                m(a.textX, b.textX, f), m(a.textAnchor, b.textAnchor, f), m(a.textBase, b.textBase, f), m(a.textSize, b.textSize, f),
                m(a.words, b.words, f), m(a.wordsX, b.wordsX, f))
            }
        }
    }

    companion object {
        /** A bar [w] by [h] at [x], [y], with its ring and time where `TimerFace` draws them. */
        fun bar(x: Float, y: Float, w: Float, h: Float, d: Float): State {
            val cy = y + h / 2f
            val ringX = x + 10 * d + 23 * d
            return State(x, y, x + w, y + h, 22 * d, ringX, cy, 19 * d, 3.5f * d,
                x + w - 6 * d - 46 * d - 6 * d, 1f, cy + 9 * d, 26 * d, 1f, ringX + 19 * d + 12 * d)
        }
    }

    private val d = resources.displayMetrics.density
    private val glass = Glass(22 * d, d, null, Glass.Depth.FLOAT).also { it.callback = this }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.display; fontFeatureSettings = "tnum"; textAlign = Paint.Align.LEFT }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private val clock = Motion.Clock()
    private val k = Motion.gentle(0f)
    private val fade = Motion.gentle(1f)
    private var from = start
    private var to: State? = null
    private var landed: () -> Unit = {}
    private var leaving = false
    /** How far along while a finger (or a screenshot) holds it; -1 once it flies on its own. */
    private var held = 0f
    /** Let go into its bar: it moves on its own now. */
    var flying = false
        private set

    init { isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun verifyDrawable(who: android.graphics.drawable.Drawable) = who === glass || super.verifyDrawable(who)

    /** Following a finger: [f] of the way from [a] to [b]. */
    fun follow(a: State, b: State, f: Float) {
        from = a; to = b; held = f.coerceIn(0f, 1f)
        invalidate()
    }

    /** Where it is now. */
    private fun now(): State {
        val t = to ?: return from
        val f = if (held >= 0f) held else k.value.coerceIn(0f, 1.05f)
        return State.lerp(from, t, f)
    }

    /** On into its bar from wherever it is, then [then] (the bar shows under it) and it fades. */
    fun fly(bar: State, then: () -> Unit) {
        from = now()
        to = bar
        landed = then
        held = if (pinned) held else -1f
        flying = true
        k.snap(0f); k.to(1f)
        clock.rest()
        postInvalidateOnAnimation()
    }

    /** Screenshots: held [f] of the way (and kept there when it's told where to fly). */
    private var pinned = false
    fun hold(f: Float) { held = f; pinned = true; invalidate() }

    /** Lets go at once (another glide started, or nowhere to land). */
    fun land() { (parent as? android.view.ViewGroup)?.removeView(this) }

    override fun onDraw(c: Canvas) {
        val dt = clock.dt(); val nowMs = clock.nowMs
        var moving = flying && k.step(dt, nowMs)
        if (leaving) moving = fade.step(dt, nowMs) or moving
        val t = Store.timer(context, id)
        val fk = if (leaving) fade.value.coerceIn(0f, 1f) else 1f
        if (fk <= 0.01f) { land(); return }
        // Letting go, all of it fades as one (its grain and edge light too).
        if (fk < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * fk).toInt())
        try { drawGlass(c, now(), t) } finally { if (fk < 1f) c.restore() }
        if (held >= 0f) return
        if (!moving && flying && !leaving) {
            // Landed: the bar shows under it, and it fades.
            leaving = true
            landed()
            fade.snap(1f); fade.to(0f)
            moving = true
        }
        if (moving && isShown) postInvalidateOnAnimation() else clock.rest()
    }

    private fun drawGlass(c: Canvas, s: State, t: Timer?) {
        // The glass: the dial's disc (a circle) spreading into the bar (a long rounded box).
        glass.radius = s.radius.coerceAtMost((s.b - s.t) / 2f).coerceAtLeast(0f)
        glass.setBounds(s.l.toInt(), s.t.toInt(), s.r.toInt(), s.b.toInt())
        glass.draw(c)
        if (t == null) return
        val left = t.remaining(SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val share = if (t.total > 0) (left.toFloat() / t.total).coerceIn(0f, 1f) else 0f
        // The ring: the dial's big one shrinking to the bar's small one at its left.
        ring.strokeWidth = s.ringW
        ring.color = Retro.withAlpha(Retro.INK, 0.08f)
        c.drawCircle(s.ringX, s.ringY, s.ringR, ring)
        ring.color = Retro.withAlpha(if (t.ringing) Retro.BRICK else Retro.MUSTARD, if (t.running) 1f else 0.6f)
        rf.set(s.ringX - s.ringR, s.ringY - s.ringR, s.ringX + s.ringR, s.ringY + s.ringR)
        // The ring drains the same way round on the dial and the bar.
        c.drawArc(rf, -90f, -360f * share, false, ring)
        // The time: from the dial's middle to the bar's right.
        val words = if (t.ringing) "Done" else Words.span(left)
        big.textSize = s.textSize
        big.color = if (t.running) Retro.INK else Retro.withAlpha(Retro.INK, 0.6f)
        val w = big.measureText(words)
        c.drawText(words, s.textX - w * s.textAnchor, s.textBase, big)
        // Its name and when it ends, coming in as it becomes the bar.
        if (s.words > 0.5f) {
            val a = ((s.words - 0.5f) * 2f).coerceIn(0f, 1f)
            val cy = (s.t + s.b) / 2f
            small.typeface = Fonts.bodyMedium; small.textSize = 14 * d; small.color = Retro.withAlpha(Retro.INK, a)
            c.drawText(t.label.ifEmpty { Words.length((t.total / 1000).toInt()) }, s.wordsX, cy - 2 * d, small)
            small.typeface = Fonts.body; small.textSize = 12 * d; small.color = Retro.withAlpha(Retro.DIM, a)
            val under = if (t.running) "Ends " + Words.clock(context, System.currentTimeMillis() + left) else "Paused"
            c.drawText(under, s.wordsX, cy + 15 * d, small)
        }
    }
}

/**
 * A new timer, typed on a keypad low in a sheet (digits fill from the right: 1, 0, 0, 0 is 10:00), with a
 * name if you like, and Start.
 */
object TimerSheet {
    fun open(host: MainActivity, screen: Screen, start: (Int, String) -> Unit): Sheet {
        val ctx: Context = host
        val d = ctx.resources.displayMetrics.density
        val s = Sheet(ctx)
        val digits = StringBuilder()
        val shown = Ui.text(ctx, "", 46f, Fonts.display, Retro.INK).apply { fontFeatureSettings = "tnum"; gravity = Gravity.CENTER }
        val startB = Ui.button(ctx, "Start", filled = true) { }
        fun seconds(): Int {
            val p = digits.toString().padStart(6, '0')
            return p.substring(0, 2).toInt() * 3600 + p.substring(2, 4).toInt() * 60 + p.substring(4, 6).toInt()
        }
        fun show() {
            val p = digits.toString().padStart(6, '0')
            shown.text = "${p.substring(0, 2)}h ${p.substring(2, 4)}m ${p.substring(4, 6)}s"
            shown.setTextColor(if (digits.isEmpty()) Retro.FAINT else Retro.INK)
            startB.alpha = if (seconds() > 0) 1f else 0.4f
        }
        s.body.addView(shown, Ui.lp(top = (6 * d).toInt(), bottom = (10 * d).toInt()))
        val name = Ui.input(ctx, "Name (optional)")
        name.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        name.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        s.body.addView(Ui.pill(ctx, null, name), Ui.lp(bottom = (12 * d).toInt()))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "00", "0", "⌫")
        for (row in keys.chunked(3)) {
            val line = Ui.hbox(ctx)
            for ((i, k) in row.withIndex()) {
                val b = TextView(ctx).apply {
                    text = k
                    gravity = Gravity.CENTER
                    typeface = Fonts.display
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                    setTextColor(Retro.INK)
                    background = Lens(d)
                    Ui.pressable(this, 0.92f)
                    contentDescription = if (k == "⌫") "Take back a digit" else k
                    setOnClickListener {
                        Buzz.buzz(it, Buzz.Kind.TICK)
                        when (k) {
                            "⌫" -> if (digits.isNotEmpty()) digits.setLength(digits.length - 1)
                            else -> for (ch in k) if (digits.length < 6 && !(digits.isEmpty() && ch == '0')) digits.append(ch)
                        }
                        show()
                    }
                    if (k == "⌫") setOnLongClickListener { digits.setLength(0); show(); Buzz.buzz(it, Buzz.Kind.LONG); true }
                }
                line.addView(b, LinearLayout.LayoutParams(0, (62 * d).toInt(), 1f).apply { if (i > 0) leftMargin = (10 * d).toInt() })
            }
            s.body.addView(line, Ui.lp(bottom = (10 * d).toInt()))
        }
        startB.setOnClickListener {
            val sec = seconds()
            if (sec <= 0) { Ui.shake(shown); Buzz.buzz(it, Buzz.Kind.REJECT); return@setOnClickListener }
            Buzz.buzz(it, Buzz.Kind.CONFIRM)
            host.hideKeyboard()
            start(sec.coerceAtMost(99 * 3600 + 59 * 60 + 59), name.text.toString().trim())
            s.close()
        }
        startB.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        s.body.addView(startB, LinearLayout.LayoutParams(Ui.MATCH, (56 * d).toInt()).apply { topMargin = (4 * d).toInt() })
        show()
        screen.addView(s, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        s.open()
        return s
    }
}
