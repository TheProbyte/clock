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
 * Timers: as many at once as you like, each a slim glass row (a small ring draining round the time left with
 * play or pause in it, its name, the time left and when it ends; a quiet +1 at the end, or reset once paused
 * part way). Tap a row to pause or go on; one that's done glows brick, and a tap stops it. Hold a row:
 * rename, reset, held Delete (with undo). Under them, the lengths you use as small chips (a tap starts one,
 * hold to take it away), and nearest the thumb the dial: turn it to a length (once round is an hour), tap
 * its middle to start, and it unwinds to 0 for the next. Type, small beside it, opens the keypad.
 */
class TimersRoom(home: HomeScreen) : Room(home) {
    override val title = "Timers"
    private val faces = ArrayList<TimerFace>()
    private var rows: LinearLayout? = null
    private var chips: LinearLayout? = null
    private var dial: TimerDial? = null
    /** Each timer's row, by id, kept while the timer is: changes move it on in place. */
    private val shown = LinkedHashMap<Long, TimerRow>()
    private var chipsFor: List<Int> = emptyList()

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

    override fun second() { for (f in faces) f.invalidate() }

    /** The keypad, for a length to the second and a name (or hold the dial's middle). */
    override fun create(v: View) {
        TimerSheet.open(host, home) { sec, label -> Timers.start(ctx, sec, label) }
    }

    override fun focus(): View? = dial

    override fun gone() { rows = null; chips = null; dial = null; shown.clear(); faces.clear(); chipsFor = emptyList() }

    /** Opens the first timer's details, as a hold would (for screenshots). */
    fun demoHold() { val row = shown.values.firstOrNull() ?: return; Store.timer(ctx, row.id)?.let { menu(row, it) } }

    /** Screenshots: the dial turned to [m] minutes. */
    fun demoDial(m: Int) = dial?.show(m)

    override fun build(into: LinearLayout) {
        shown.clear(); faces.clear(); chipsFor = emptyList()
        val r = Ui.vbox(ctx)
        rows = r
        into.addView(r, Ui.lp())
        val dl = TimerDial(ctx, start = { sec -> Timers.start(ctx, sec) }, held = { create(it) })
        dial = dl
        into.addView(dl, Ui.lp(top = (2 * d).toInt()))
        if (opening) dl.reveal()
        // The lengths you use, under the dial, nearest the thumb.
        val ch = Ui.hbox(ctx)
        ch.gravity = Gravity.CENTER_HORIZONTAL
        chips = ch
        into.addView(ch, Ui.lp(top = (6 * d).toInt(), bottom = (4 * d).toInt()))
        fill(false)
    }

    /** Timers changing move only the rows and chips: the dial keeps turning (or unwinding) where it is. */
    override fun update(): Boolean {
        if (rows == null) return false
        fill(true)
        return true
    }

    private fun fill(animate: Boolean) {
        val r = rows ?: return
        // In the order they were made, so nothing changes places as one pauses, goes on or rings.
        val timers = Store.timers(ctx).sortedBy { it.id }
        val ids = timers.map { it.id }
        if (ids != shown.keys.toList()) {
            val moving = (0 until r.childCount).map { r.getChildAt(it) } + listOfNotNull(dial, chips)
            Motion.flip(moving) {
                // Gone ones fade where they were; new ones fade in where they land.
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
                    if (animate) { Motion.put(row, false); Motion.show(row, true, lift = 12f) }
                }
            }
        }
        for (row in shown.values) row.update(animate)
        fillChips(animate)
    }

    private fun fillChips(animate: Boolean) {
        val ch = chips ?: return
        val want = lengths()
        if (want == chipsFor) return
        chipsFor = want
        ch.removeAllViews()
        for ((i, sec) in want.withIndex()) {
            val chip = Ui.text(ctx, Words.length(sec), 13.5f, Fonts.bodyMedium, Retro.INK).apply {
                gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
                background = Lens(d)
                isSingleLine = true
                contentDescription = "Start a " + Words.length(sec) + " timer"
            }
            chip.setOnClickListener { Buzz.buzz(it, Buzz.Kind.CONFIRM); Timers.start(ctx, sec) }
            Hold.attach(chip) { _, _ -> chipMenu(chip, sec) }
            ch.addView(chip, LinearLayout.LayoutParams(Ui.WRAP, (38 * d).toInt()).apply { if (i > 0) leftMargin = (8 * d).toInt() })
        }
        if (animate) Motion.enter((0 until ch.childCount).map { ch.getChildAt(it) }, step = 46L)
    }

    /** 4 lengths: the ones you used (newest first), filled up with usual ones; smallest first. */
    private fun lengths(): List<Int> {
        val used = ChimeApp.prefs(ctx).presets
        val usual = listOf(60, 300, 600, 1500, 1800, 3600)
        return (used + usual.filter { it !in used }).take(4).sorted()
    }

    private fun chipMenu(anchor: View, sec: Int): Held {
        val prefs = ChimeApp.prefs(ctx)
        val rows = listOf(MenuPop.Row("Start it", Glyphs.G.PLAY) { Timers.start(ctx, sec) },
            MenuPop.Row("Take away", Glyphs.G.CLOSE, Retro.BRICK) {
            val before = prefs.presets
            prefs.presets = before.filter { it != sec }
            // A usual one taken away is kept out by putting the next usual one ahead of it.
            if (sec !in before) prefs.presets = (lengths().filter { it != sec } + listOf(60, 300, 600, 1500, 1800, 3600).filter { it != sec }).distinct().take(4)
            fill(true)
            host.undo.show(Words.length(sec) + " taken away") { prefs.presets = before; fill(true) }
        })
        val ends = Words.clock(ctx, System.currentTimeMillis() + sec * 1000L)
        val header = Facts.view(ctx, Words.length(sec), "Started now, it ends at $ends", emptyList())
        return MenuPop(ctx, anchor, rows, host::note, beside = true, header = header).also { it.open(home) }
    }

    /**
     * A timer in one slim row: tap it to pause or go on (done: to stop); +1 or reset, quiet, at the end,
     * changing into each other as it pauses and goes on. Hold it for what it is and what can be done.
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
                if (Store.timer(ctx, id) == null) return@setOnClickListener
                Buzz.buzz(it, Buzz.Kind.TICK)
                if (end.resets) Timers.reset(ctx, id) else Timers.addMinute(ctx, id)
                if (!end.resets) face.bump()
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
            end.set(resets = !t.running && !t.ringing && t.left != t.total, animate = animate)
            face.invalidate()
            contentDescription = (t.label.ifEmpty { "Timer" }) + ", " + Words.length((t.total / 1000).toInt())
        }
    }

    private fun menu(anchor: View, t: Timer): Held {
        val rows = ArrayList<MenuPop.Row>()
        rows.add(MenuPop.Row("Rename", Glyphs.G.EDIT) { rename(t) })
        if (t.left != t.total || t.running) rows.add(MenuPop.Row("Reset", Glyphs.G.RESTORE) { Timers.reset(ctx, t.id) })
        rows.add(MenuPop.Row("Delete", Glyphs.G.TRASH, Retro.BRICK, holdMs = 600L) {
            if (t.ringing) RingService.send(ctx, RingService.STOP)
            val gone = Timers.remove(ctx, t.id) ?: return@Row
            host.undo.show("Timer deleted") { Store.editTimers(ctx, "undo delete") { it.add(gone) } }
        })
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

/** A timer row's quiet end: +1 while it runs or waits, reset once paused part way; the two turn into each other. */
@SuppressLint("ViewConstructor")
class EndTap(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val k = Motion.pop(-1f)
    private val clock = Motion.Clock()
    var resets = false
        private set

    init {
        isClickable = true
        background = Lens(d)
        Ui.pressable(this, 0.9f)
    }

    fun set(resets: Boolean, animate: Boolean) {
        this.resets = resets
        contentDescription = if (resets) "Reset" else "Add a minute"
        val want = if (resets) 1f else 0f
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
        // +1 turns away as reset turns in.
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
            Glyphs.draw(c, Glyphs.G.RESTORE, cx, cy, 18 * d * (0.7f + 0.3f * back), line)
            c.restore()
        }
    }
}

/**
 * The dial for a new timer, near the thumb: put a thumb on the ring and turn it (once round is an hour,
 * round again adds hours, up to 12), landing on a whole minute with a tick for each; flicked, it spins on
 * and slows. The length sits big in the middle; tap the middle to start it, and the dial unwinds to 0.
 */
@SuppressLint("ViewConstructor")
class TimerDial(ctx: Context, private val start: (Int) -> Unit, private val held: (View) -> Unit = {}) : View(ctx) {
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
    /** On the ring, but not yet known: turning it, or swiping past it to the next room. */
    private var deciding = false
    private var tapping = false
    private val holdMiddle = Runnable {
        if (!tapping) return@Runnable
        tapping = false
        press.to(0f); animateNow()
        Buzz.buzz(this, Buzz.Kind.LONG)
        held(this)
    }
    private var downX = 0f
    private var downY = 0f
    private var lastAngle = 0f
    private var lastT = 0L
    private var v = 0f
    private var spinning = false
    private val land = Motion.settle()
    private var landing = false
    /** Unwinding to 0 after a start (or a press on the middle, while it's held). */
    private val unwind = Motion.text(0f)
    private var unwinding = false
    private val press = Motion.press()
    private var lastWhole = 0
    private var buzzedAt = 0L
    /** 0 → 1 as the ticks come in round the ring, arriving. */
    private val round = Spring(1f, 60f, 1f)

    fun reveal() {
        if (!Motion.on) return
        round.snap(0f); round.to(1f, 100L, clock.nowMs); clock.rest(); postInvalidateOnAnimation()
    }

    init {
        isClickable = true
        contentDescription = said()
    }

    /** Screenshots: the dial set to [m] minutes. */
    fun show(m: Int) { at = m.toFloat(); lastWhole = m; contentDescription = said(); invalidate() }

    private val minutes get() = Math.round(at).coerceIn(0, most.toInt())
    private fun said() = if (minutes == 0) "Timer dial. Turn the ring to set a length" else "Timer dial, ${Words.length(minutes * 60)}. Tap the middle to start, hold it to type a time"

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, minOf(width, (300 * d).toInt()))
    }

    private val cx get() = width / 2f
    private val cy get() = height / 2f
    private val outer get() = minOf(width, height) / 2f - 14 * d
    private val inner get() = outer - 34 * d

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
     * The ring turns under a thumb going round it; a thumb going sideways across it (anywhere but the knob)
     * is swiping to the next room, and is let go to home. The middle: tap to start, hold for the keypad.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = hypot(e.x - cx, e.y - cy)
                if (r > outer + 22 * d) return false
                downX = e.x; downY = e.y
                spinning = false; landing = false; v = 0f
                if (unwinding) { unwinding = false; at = unwind.value.coerceAtLeast(0f) }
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

    private fun tapped() {
        val m = minutes
        if (m <= 0) {
            Buzz.buzz(this, Buzz.Kind.REJECT)
            Ui.shake(this)
            return
        }
        Buzz.buzz(this, Buzz.Kind.CONFIRM)
        start(m * 60)
        // Unwind to 0 for the next one.
        spinning = false; landing = false
        if (!Motion.on) { at = 0f; lastWhole = 0; contentDescription = said(); invalidate(); return }
        unwind.snap(at)
        unwind.to(0f)
        unwinding = true
        animateNow()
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
        if (unwinding) {
            val still = !unwind.step(dt, nowMs)
            at = unwind.value.coerceAtLeast(0f)
            if (still) { unwinding = false; at = 0f; lastWhole = 0; contentDescription = said() } else moving = true
        }
        if (press.step(dt, nowMs)) moving = true
        if (round.value < 1f && round.step(dt, nowMs)) moving = true
        val rv = round.value

        val o = outer
        val tr = o - 17 * d
        // The glass disc in the middle (pressed in a little when you tap it), and the track round it.
        if (shadedFor != o) {
            shadedFor = o
            disc.shader = android.graphics.LinearGradient(0f, cy - inner, 0f, cy + inner, Retro.withAlpha(Retro.INK, 0.075f), Retro.withAlpha(Retro.INK, 0.025f), android.graphics.Shader.TileMode.CLAMP)
            rim.shader = android.graphics.LinearGradient(0f, cy - inner, 0f, cy + inner, Retro.withAlpha(Retro.INK, 0.22f), Retro.withAlpha(Retro.INK, 0f), android.graphics.Shader.TileMode.CLAMP)
        }
        val pk = press.value.coerceIn(0f, 1.2f)
        val ir = inner * (1f - 0.04f * pk)
        c.drawCircle(cx, cy, ir, disc)
        rim.strokeWidth = 1.2f * d
        c.drawCircle(cx, cy, ir, rim)
        ring.strokeWidth = 26 * d
        ring.color = Retro.withAlpha(Retro.INK, if (gripped) 0.08f else 0.045f)
        c.drawCircle(cx, cy, tr, ring)
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90.0)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val long = i % 5 == 0
            tick.color = Retro.withAlpha(Retro.INK, (if (long) 0.34f else 0.14f) * (if (rv < 1f) ((rv * 66f - i) / 6f).coerceIn(0f, 1f) else 1f))
            tick.strokeWidth = (if (long) 2f else 1.4f) * d
            val r1 = tr - (if (long) 7 else 4) * d
            val r2 = tr + (if (long) 7 else 4) * d
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r2, cy + sa * r2, tick)
        }
        // How far it's turned: whole hours as a full faint ring, the minutes over it in mustard.
        val m = at.coerceIn(0f, most)
        val hours = (m / 60f).toInt()
        val part = m - hours * 60
        rf.set(cx - tr, cy - tr, cx + tr, cy + tr)
        ring.strokeWidth = 6 * d
        if (hours > 0) {
            ring.color = Retro.withAlpha(Retro.MUSTARD, 0.3f)
            c.drawCircle(cx, cy, tr, ring)
        }
        if (part > 0.05f) {
            ring.color = Retro.withAlpha(Retro.MUSTARD, 0.85f * (part / 2f).coerceAtMost(1f).coerceAtLeast(if (hours > 0) 1f else 0f))
            c.drawArc(rf, -90f, part * 6f, false, ring)
        }
        // The knob where it's set, with a soft light.
        val ka = Math.toRadians(part * 6.0 - 90.0)
        val kx = cx + cos(ka).toFloat() * tr
        val ky = cy + sin(ka).toFloat() * tr
        glow.color = Retro.withAlpha(Retro.MUSTARD, if (gripped) 0.24f else 0.14f)
        c.drawCircle(kx, ky, (if (gripped) 22 else 18) * d, glow)
        knob.color = if (m > 0.05f) Retro.MUSTARD else Retro.withAlpha(Retro.MUSTARD, 0.6f)
        c.drawCircle(kx, ky, (if (gripped) 12 else 10) * d, knob)

        // The length, big, and what a tap does.
        val whole = minutes
        val words = if (whole == 0) "0:00" else Words.span(whole * 60_000L)
        big.typeface = Fonts.display
        big.color = if (whole == 0) Retro.withAlpha(Retro.INK, 0.45f) else Retro.INK
        big.textSize = (ir * 0.42f).coerceAtMost(58 * d)
        c.drawText(words, cx, cy + big.textSize * 0.3f, big)
        small.textSize = 13 * d
        small.color = if (whole == 0) Retro.DIM else Retro.MUSTARD
        c.drawText(if (unwinding) "Started" else if (whole == 0) "Turn it, or hold to type" else "Tap to start", cx, cy + big.textSize * 0.3f + 26 * d, small)
        if (moving && isShown) postInvalidateOnAnimation() else clock.rest()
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
