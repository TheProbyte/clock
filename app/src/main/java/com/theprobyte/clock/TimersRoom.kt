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
    private var shownIds: List<String> = emptyList()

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

    /** The keypad, for a length to the second and a name. */
    override fun create(v: View) {
        TimerSheet.open(host, home) { sec, label -> Timers.start(ctx, sec, label) }
    }

    override fun gone() { rows = null; chips = null; dial = null }

    /** Screenshots: the dial turned to [m] minutes. */
    fun demoDial(m: Int) = dial?.show(m)

    override fun build(into: LinearLayout) {
        val r = Ui.vbox(ctx)
        rows = r
        into.addView(r, Ui.lp())
        val ch = Ui.hbox(ctx)
        ch.gravity = Gravity.CENTER_HORIZONTAL
        chips = ch
        into.addView(ch, Ui.lp(top = (4 * d).toInt(), bottom = (4 * d).toInt()))

        val stage = FrameLayout(ctx)
        val dl = TimerDial(ctx) { sec -> Timers.start(ctx, sec) }
        dial = dl
        stage.addView(dl, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        // Type: small, beside the dial, for seconds or a name.
        val box = Ui.vbox(ctx)
        box.gravity = Gravity.CENTER_HORIZONTAL
        val b = RoundButton(ctx, Glyphs.G.EDIT) { create(it) }
        b.size = 44
        b.contentDescription = "Type a length"
        box.addView(b)
        box.addView(Ui.text(ctx, "Type", 11.5f, Fonts.bodyMedium, Retro.DIM).apply { gravity = Gravity.CENTER }, Ui.lp(top = (3 * d).toInt()))
        stage.addView(box, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.END).apply { rightMargin = (2 * d).toInt() })
        into.addView(stage, Ui.lp(bottom = (2 * d).toInt()))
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
        val timers = Store.timers(ctx)
        // Done ones first, then running by when they end, then paused.
        val el = SystemClock.elapsedRealtime()
        val order = timers.sortedWith(compareBy<Timer>({ if (it.ringing) 0 else if (it.running) 1 else 2 }, { it.remaining(el) }))
        val ids = order.map { "${it.id}:${it.running}:${it.ringing}:${it.left != it.total}" }
        if (ids != shownIds) {
            val before = shownIds.map { it.substringBefore(':') }.toSet()
            shownIds = ids
            faces.clear()
            r.removeAllViews()
            for (t in order) {
                val row = row(t)
                r.addView(row, Ui.lp(bottom = (8 * d).toInt()))
                // A new one fades in where it lands.
                if (animate && t.id.toString() !in before) { Motion.put(row, false); Motion.show(row, true, lift = 12f) }
            }
        } else for (f in faces) f.invalidate()
        val ch = chips ?: return
        ch.removeAllViews()
        for ((i, sec) in lengths().withIndex()) {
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
    }

    /** 4 lengths: the ones you used (newest first), filled up with usual ones; smallest first. */
    private fun lengths(): List<Int> {
        val used = ChimeApp.prefs(ctx).presets
        val usual = listOf(60, 300, 600, 1500, 1800, 3600)
        return (used + usual.filter { it !in used }).take(4).sorted()
    }

    private fun chipMenu(anchor: View, sec: Int): Held {
        val prefs = ChimeApp.prefs(ctx)
        val rows = listOf(MenuPop.Row("Take away", Glyphs.G.CLOSE, Retro.BRICK) {
            val before = prefs.presets
            prefs.presets = before.filter { it != sec }
            // A usual one taken away is kept out by putting the next usual one ahead of it.
            if (sec !in before) prefs.presets = (lengths().filter { it != sec } + listOf(60, 300, 600, 1500, 1800, 3600).filter { it != sec }).distinct().take(4)
            fill(true)
            host.undo.show(Words.length(sec) + " taken away") { prefs.presets = before; fill(true) }
        })
        return MenuPop(ctx, anchor, rows, host::note, beside = true).also { it.open(home) }
    }

    /** A timer in one slim row: tap it to pause or go on (done: to stop); +1 or reset, quiet, at the end. */
    private fun row(t: Timer): View {
        val c = Ui.hbox(ctx)
        c.gravity = Gravity.CENTER_VERTICAL
        c.background = Glass(22 * d, d, null, if (t.ringing) Glass.Depth.FLOAT else Glass.Depth.PANEL).apply {
            if (t.ringing) { glow = Retro.BRICK; glowX = 40 * d; glowY = 30 * d }
        }
        c.setPadding((10 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
        val face = TimerFace(ctx, t.id)
        faces.add(face)
        face.setOnClickListener {
            Buzz.buzz(it, if (t.ringing) Buzz.Kind.CONFIRM else Buzz.Kind.TICK)
            if (t.ringing) Timers.reset(ctx, t.id) else Timers.toggle(ctx, t.id)
        }
        Hold.attach(face) { _, _ -> menu(c, t) }
        c.addView(face, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        if (!t.ringing) {
            val end: View = if (!t.running && t.left != t.total) GlyphTap(ctx, Glyphs.G.RESTORE) { Timers.reset(ctx, t.id) }.apply { contentDescription = "Reset" }
            else Ui.text(ctx, "+1", 15f, Fonts.bodyMedium, Retro.DIM).apply {
                gravity = Gravity.CENTER
                contentDescription = "Add 1 minute"
                Ui.pressable(this, 0.9f)
                setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); Timers.addMinute(ctx, t.id) }
            }
            c.addView(end, LinearLayout.LayoutParams((46 * d).toInt(), (46 * d).toInt()))
        }
        c.contentDescription = (t.label.ifEmpty { "Timer" }) + ", " + Words.length((t.total / 1000).toInt())
        return c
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
        return MenuPop(ctx, anchor, rows, host::note, beside = true).also { it.open(home) }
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

    init {
        isClickable = true
        Ui.pressable(this, 0.98f)
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (54 * d).toInt())

    override fun onDraw(c: Canvas) {
        val t = Store.timer(context, id) ?: return
        val el = SystemClock.elapsedRealtime()
        val left = t.remaining(el).coerceAtLeast(0L)
        val k = if (t.total > 0) (left.toFloat() / t.total).coerceIn(0f, 1f) else 0f
        val r = 19 * d
        val cx = r + 4 * d
        val cy = height / 2f
        ring.strokeWidth = 3.5f * d
        ring.color = Retro.withAlpha(Retro.INK, 0.08f)
        c.drawCircle(cx, cy, r, ring)
        val urgent = t.ringing || (t.running && left < 10_000L)
        ring.color = if (urgent) Retro.BRICK else if (t.running) Retro.MUSTARD else Retro.withAlpha(Retro.MUSTARD, 0.55f)
        rf.set(cx - r, cy - r, cx + r, cy + r)
        if (t.ringing) c.drawCircle(cx, cy, r, ring) else c.drawArc(rf, -90f, -360f * k, false, ring)
        ink.color = if (t.ringing) Retro.BRICK else Retro.withAlpha(Retro.INK, 0.8f)
        ink.strokeWidth = 1.8f * d
        Glyphs.draw(c, if (t.ringing) Glyphs.G.CLOSE else if (t.running) Glyphs.G.PAUSE else Glyphs.G.PLAY, cx, cy, 15 * d, ink)
        // The time left, at the right.
        big.typeface = Fonts.display
        big.textSize = 26 * d
        big.color = if (t.ringing) Retro.BRICK else if (t.running) Retro.INK else Retro.withAlpha(Retro.INK, 0.6f)
        val words = if (t.ringing) "Done" else Words.span(left)
        c.drawText(words, width - 6 * d, cy + 9 * d, big)
        val room = width - 6 * d - big.measureText(words) - 12 * d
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
        val under = when {
            t.ringing -> "Tap to stop"
            t.running -> "Ends " + Words.clock(context, System.currentTimeMillis() + left)
            left == t.total -> "Ready"
            else -> "Paused"
        }
        c.drawText(fit(under, room - x), x, cy + 15 * d, small)
    }

    private fun fit(s: String, w: Float): String {
        if (small.measureText(s) <= w || s.length < 2) return s
        var n = s.length
        while (n > 1 && small.measureText(s, 0, n) + small.measureText("…") > w) n--
        return s.substring(0, n) + "…"
    }
}

/**
 * The dial for a new timer, near the thumb: put a thumb on the ring and turn it (once round is an hour,
 * round again adds hours, up to 12), landing on a whole minute with a tick for each; flicked, it spins on
 * and slows. The length sits big in the middle; tap the middle to start it, and the dial unwinds to 0.
 */
@SuppressLint("ViewConstructor")
class TimerDial(ctx: Context, private val start: (Int) -> Unit) : View(ctx) {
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
    private var tapping = false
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

    init {
        isClickable = true
        contentDescription = said()
    }

    /** Screenshots: the dial set to [m] minutes. */
    fun show(m: Int) { at = m.toFloat(); lastWhole = m; contentDescription = said(); invalidate() }

    private val minutes get() = Math.round(at).coerceIn(0, most.toInt())
    private fun said() = if (minutes == 0) "Timer dial. Turn the ring to set a length" else "Timer dial, ${Words.length(minutes * 60)}. Tap the middle to start"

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

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = hypot(e.x - cx, e.y - cy)
                if (r > outer + 26 * d) return false
                downX = e.x; downY = e.y
                spinning = false; landing = false; v = 0f
                if (unwinding) { unwinding = false; at = unwind.value }
                gripped = r > inner * 0.62f
                tapping = !gripped
                // The ring keeps the thumb; the middle lets a sideways swipe go to the next room.
                if (gripped) parent?.requestDisallowInterceptTouchEvent(true)
                if (tapping) { press.to(1f); animateNow() }
                lastAngle = angleOf(e.x, e.y)
                lastT = System.nanoTime()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (tapping && hypot(e.x - downX, e.y - downY) > 12 * d) { tapping = false; press.to(0f); animateNow() }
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
                if (tapping) {
                    tapping = false
                    press.to(0f)
                    if (e.actionMasked == MotionEvent.ACTION_UP) tapped()
                    animateNow()
                    return true
                }
                if (!gripped) return true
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
            tick.color = Retro.withAlpha(Retro.INK, if (long) 0.34f else 0.14f)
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
        c.drawText(if (unwinding) "Started" else if (whole == 0) "Turn the ring" else "Tap to start", cx, cy + big.textSize * 0.3f + 26 * d, small)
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
