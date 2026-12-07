package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.cos
import kotlin.math.sin

/**
 * The stopwatch: the laps at the top to read, the face low in thumb's reach, and the face is all you tap:
 * once to start, again to pause. One small glass button fades in beside it: Lap while it runs, Reset
 * while it's paused (the face winds back to 0, undone with the pill). Nothing else on the page moves.
 * It carries on in the background, with a notification (Lap, Pause), and after a restart.
 */
class StopwatchRoom(home: HomeScreen) : Room(home) {
    override val title = "Stopwatch"
    private var face: WatchFace? = null
    private var laps: LapsView? = null
    private var side: LinearLayout? = null
    private var sideGlyph: RoundButton? = null
    private var sideWords: android.widget.TextView? = null

    private fun watch() = Store.stopwatch(ctx)

    override fun aside(): String {
        val s = watch()
        return when {
            s.running && s.laps.isNotEmpty() -> "Lap ${s.laps.size + 1}"
            s.running -> "Running"
            s.before > 0L -> "Paused"
            else -> ""
        }
    }

    /** Start or pause (the face, Android's own). */
    private fun toggle() {
        val e = SystemClock.elapsedRealtime()
        Store.editStopwatch(ctx) { s -> if (s.running) s.pause(e) else s.start(e) }
    }

    override fun create(v: View) = toggle()

    override fun focus(): View? = face

    override fun gone() { face = null; laps = null; side = null; sideGlyph = null; sideWords = null }

    override fun build(into: LinearLayout) {
        val l = LapsView(ctx)
        laps = l
        l.setOnClickListener { allLaps() }
        into.addView(l, Ui.lp(bottom = (8 * d).toInt()))

        val stage = FrameLayout(ctx)
        val f = WatchFace(ctx)
        face = f
        if (opening) f.reveal()
        f.setOnClickListener { Buzz.buzz(it, Buzz.Kind.CONFIRM); toggle() }
        Hold.attach(f) { _, _ -> details(f) }
        stage.addView(f, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))

        // The small button: Lap while running, Reset while paused; faded away at 0.
        val box = Ui.vbox(ctx)
        box.gravity = Gravity.CENTER_HORIZONTAL
        val b = RoundButton(ctx, Glyphs.G.FLAG) { sidePressed() }
        b.size = 44
        val w = Ui.text(ctx, "Lap", 11.5f, Fonts.bodyMedium, Retro.DIM).apply { gravity = Gravity.CENTER }
        box.addView(b)
        box.addView(w, Ui.lp(top = (3 * d).toInt()))
        side = box; sideGlyph = b; sideWords = w
        stage.addView(box, FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.END).apply { rightMargin = (2 * d).toInt() })
        into.addView(stage, Ui.lp(bottom = (2 * d).toInt()))
        update(false)
    }

    override fun update(): Boolean { update(true); return face != null }

    private fun update(animate: Boolean) {
        val s = watch()
        face?.invalidate()
        laps?.set(s, animate)
        val box = side ?: return
        val b = sideGlyph ?: return
        val w = sideWords ?: return
        val shown = s.running || s.before > 0L
        val reset = !s.running && s.before > 0L
        val glyph = if (reset) Glyphs.G.RESTORE else Glyphs.G.FLAG
        val words = if (reset) "Reset" else "Lap"
        if (!animate || !Motion.on) {
            b.glyph = glyph; w.text = words; b.contentDescription = words; b.invalidate()
            Motion.put(box, shown)
            box.visibility = if (shown) View.VISIBLE else View.INVISIBLE
            return
        }
        if (shown && box.visibility == View.VISIBLE && b.glyph != glyph && box.alpha > 0.5f) {
            // Lap to Reset (or back): the button dips, changes and comes back.
            box.animate().setStartDelay(0).alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(110L).withEndAction {
                b.glyph = glyph; w.text = words; b.contentDescription = words; b.invalidate()
                box.animate().setStartDelay(0).alpha(1f).scaleX(1f).scaleY(1f).setDuration(200L).start()
            }.start()
            return
        }
        b.glyph = glyph; w.text = words; b.contentDescription = words; b.invalidate()
        box.scaleX = 1f; box.scaleY = 1f
        if (shown != (box.visibility == View.VISIBLE && box.alpha > 0.01f)) {
            Motion.show(box, shown, lift = 8f)
            if (!shown) box.postDelayed({ if (box.visibility == View.GONE) box.visibility = View.INVISIBLE }, 600L)
        }
    }

    private fun sidePressed() {
        val s = watch()
        val e = SystemClock.elapsedRealtime()
        if (s.running) { Store.editStopwatch(ctx) { it.lap(e) }; face?.lapped() }
        else if (s.before > 0L) {
            val kept = Stopwatch.fromJson(s.toJson())
            face?.windBack(s.total(e))
            Store.editStopwatch(ctx) { it.reset() }
            host.undo.show("Stopwatch reset") { Store.editStopwatch(ctx) { w -> w.before = kept.before; w.laps.clear(); w.laps.addAll(kept.laps) } }
        }
    }

    /** Opens the face's details, as a hold would (for screenshots). */
    fun demoHold() { face?.let { details(it) } }

    /** Held: the time so far, the laps (fastest, slowest, the usual one) and what can be done. */
    private fun details(anchor: View): Held {
        val s = watch()
        val e = SystemClock.elapsedRealtime()
        val total = s.total(e)
        val splits = s.splits()
        val sub = when {
            s.running && s.startedWall > 0L -> "Running since " + Words.clock(ctx, s.startedWall - s.before)
            s.running -> "Running"
            total > 0L -> "Paused"
            else -> "Tap the face to start"
        }
        val facts = ArrayList<Pair<String, String>>()
        facts.add(hundredths(total) to "So far")
        facts.add(splits.size.toString() to if (splits.size == 1) "Lap" else "Laps")
        if (splits.size >= 2) {
            facts.add(hundredths(splits.min()) to "Fastest")
            facts.add(hundredths(splits.max()) to "Slowest")
            facts.add(hundredths(splits.sum() / splits.size) to "Average lap")
            facts.add(hundredths(splits.max() - splits.min()) to "Spread")
        }
        val rows = ArrayList<MenuPop.Row>()
        if (s.running) rows.add(MenuPop.Row("Lap", Glyphs.G.FLAG) { sidePressed() })
        rows.add(MenuPop.Row(if (s.running) "Pause" else if (total > 0L) "Go on" else "Start", if (s.running) Glyphs.G.PAUSE else Glyphs.G.PLAY) { toggle() })
        if (splits.isNotEmpty()) rows.add(MenuPop.Row("Copy the times", Glyphs.G.COPY) {
            val text = buildString {
                for ((i, sp) in splits.withIndex()) append("Lap ${i + 1}  ${hundredths(sp)}  ${hundredths(s.laps[i])}\n")
                append("Total  ${hundredths(s.total(SystemClock.elapsedRealtime()))}")
            }
            ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Stopwatch", text))
            host.note("Times copied")
        })
        if (!s.running && total > 0L) rows.add(MenuPop.Row("Reset", Glyphs.G.RESTORE, gap = true) { sidePressed() })
        val header = Facts.view(ctx, "Stopwatch", sub, facts, if (s.running) Retro.MUSTARD else Retro.TEAL)
        return MenuPop(ctx, anchor, rows, host::note, beside = true, header = header).also { it.open(home) }
    }

    /** Every lap, in a sheet (newest first). */
    private fun allLaps() {
        val s = watch()
        if (s.laps.size <= LapsView.ROWS) return
        val sheet = Sheet(ctx)
        sheet.body.addView(Ui.title(ctx, "${s.laps.size} laps", 24f), Ui.lp(bottom = (10 * d).toInt()))
        val splits = s.splits()
        val ext = s.extremes()
        val rows = ArrayList<View>()
        for (i in s.laps.indices.reversed()) {
            val r = Ui.hbox(ctx)
            r.gravity = Gravity.CENTER_VERTICAL
            r.minimumHeight = (42 * d).toInt()
            val color = when (i) { ext?.first -> Retro.TEAL; ext?.second -> Retro.BRICK; else -> Retro.INK }
            r.addView(Ui.text(ctx, "Lap ${i + 1}", 14f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            r.addView(Ui.text(ctx, hundredths(splits[i]), 16f, Fonts.bodyMedium, color).apply { fontFeatureSettings = "tnum" },
                LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { rightMargin = (18 * d).toInt() })
            r.addView(Ui.text(ctx, hundredths(s.laps[i]), 14f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END },
                LinearLayout.LayoutParams((86 * d).toInt(), Ui.WRAP))
            rows.add(r)
        }
        sheet.body.addView(SettingsUi.group(ctx, rows).apply { setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0) }, Ui.lp())
        home.addView(sheet, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        sheet.open()
    }

    companion object {
        /** "1:05.20", "1:02:03.45": what a stopwatch shows. */
        fun hundredths(ms: Long): String {
            val t = ms.coerceAtLeast(0L)
            val total = t / 1000
            val h = total / 3600
            val m = (total / 60) % 60
            val s = total % 60
            val cs = (t / 10) % 100
            val base = if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
            return base + "." + cs.toString().padStart(2, '0')
        }
    }
}

/**
 * The stopwatch's face, a button in itself, glass like every button: 60 ticks lighting round as the seconds
 * go, a mustard tail sweeping behind the second's dot, the minutes of the hour as a thin teal ring inside,
 * the time big in the middle (hundredths smaller) and this lap or what a tap does under it. Starting and
 * pausing fade its light in and out (`live`); nothing pops. Reset is still (`windBack`): nothing runs
 * back; the dot, its tail, the lit ticks and the minutes' ring fade out where they are, and the time fades
 * over to 0:00.00. Redrawn every frame only while it runs or something on it is still moving.
 */
@SuppressLint("ViewConstructor")
class WatchFace(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tail = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val warm = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private var sweep: SweepGradient? = null
    private var shadedFor = 0f
    private val turn = android.graphics.Matrix()
    /** How lit the face is: 1 while running, fading as it pauses. */
    private val live = Motion.gentle(0f)
    /** Resetting: a slow, even fade from where it was (0 → 1 here, so [out] goes 1 → 0), while [from] is what it showed. */
    private val wind = Motion.Glide(1100f)
    private var from = 0L
    /** What the line under the time said as it was reset. */
    private var fromUnder = ""
    /** A soft flash of the second's dot on a lap. */
    private val flash = Motion.settle(0f)
    private val clock = Motion.Clock()
    private var first = true

    init {
        contentDescription = "Stopwatch. Tap to start or pause"
        Ui.pressable(this, 0.98f)
    }

    /** Reset: the face shows [total] winding back to 0. */
    fun windBack(total: Long) {
        if (!Motion.on || total <= 0L) return
        from = total
        val s = Store.stopwatch(context)
        fromUnder = if (s.laps.isNotEmpty()) "Lap ${s.laps.size + 1} · " + StopwatchRoom.hundredths(total - s.laps.last()) else "Paused · tap to go on"
        wind.start()
        clock.rest()
        invalidate()
    }

    fun lapped() {
        if (!Motion.on) return
        flash.snap(1f); flash.to(0f); clock.rest(); invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, minOf(width, (310 * d).toInt()))
    }

    /** 0 → 1 as the ticks come in round the face, arriving. */
    private val round = Motion.Glide(1400f)

    fun reveal() {
        if (!Motion.on) return
        round.start(120L); clock.rest(); postInvalidateOnAnimation()
    }

    private val bigCells = Cells()
    private val csCells = Cells()
    private val smallCells = Cells()
    private val mainBuf = CharArray(12)
    private val csBuf = charArrayOf('.', '0', '0')
    private val lapBuf = CharArray(16)
    private var lapWords = ""
    private var lapWordsFor = -1
    private var sizedFor = -1
    private var sizedR = 0f
    private var size = 0f

    /** "12:05" or "1:02:05" written into [b]; returns how many letters. */
    private fun clockInto(b: CharArray, ms: Long): Int {
        val t = ms.coerceAtLeast(0L) / 1000
        val h = t / 3600
        val m = (t / 60) % 60
        val sec = t % 60
        var i = 0
        if (h > 0) {
            val hs = h.toString()
            for (ch in hs) b[i++] = ch
            b[i++] = ':'
            b[i++] = '0' + (m / 10).toInt()
        } else if (m >= 10) b[i++] = '0' + (m / 10).toInt()
        b[i++] = '0' + (m % 10).toInt()
        b[i++] = ':'
        b[i++] = '0' + (sec / 10).toInt()
        b[i++] = '0' + (sec % 10).toInt()
        return i
    }

    override fun onDraw(c: Canvas) {
        val s = Store.stopwatch(context)
        val e = SystemClock.elapsedRealtime()
        // The springs, stepped here: live follows running, wind and flash settle.
        if (first) { first = false; live.snap(if (s.running) 1f else 0f) }
        live.to(if (s.running) 1f else 0f)
        val dt = clock.dt(); val nowMs = clock.nowMs
        if (!Motion.on) { live.snap(live.target); wind.end(); flash.snap(flash.target) }
        val moving = live.step(dt, nowMs) or wind.step(dt) or flash.step(dt, nowMs) or round.step(dt)
        val rv = round.value
        val winding = wind.running && from > 0L
        // Resetting, everything stays where it was and only its light goes, evenly: [out] from 1 to 0.
        val out = if (winding) 1f - wind.value else 1f
        val total = if (winding) from else s.total(e)
        // Never lighter than it was: a paused face only dims further as it resets.
        val lv = if (winding) minOf(out, live.value.coerceIn(0f, 1f)) else live.value.coerceIn(0f, 1f)
        val sec = (total % 60_000L) / 1000f
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 14 * d
        val inner = r - 22 * d

        // The glass: a disc a shade lighter at the top, a light rim along its upper edge, warming while it runs.
        if (shadedFor != r) {
            shadedFor = r
            disc.shader = android.graphics.LinearGradient(0f, cy - inner, 0f, cy + inner, Retro.withAlpha(Retro.INK, 0.075f), Retro.withAlpha(Retro.INK, 0.025f), android.graphics.Shader.TileMode.CLAMP)
            rim.shader = android.graphics.LinearGradient(0f, cy - inner, 0f, cy + inner, Retro.withAlpha(Retro.INK, 0.22f), Retro.withAlpha(Retro.INK, 0f), android.graphics.Shader.TileMode.CLAMP)
            warm.shader = android.graphics.RadialGradient(cx, cy, inner, Retro.withAlpha(Retro.MUSTARD, 0f), Retro.withAlpha(Retro.MUSTARD, 0.14f), android.graphics.Shader.TileMode.CLAMP)
            sweep = SweepGradient(cx, cy, intArrayOf(Retro.withAlpha(Retro.MUSTARD, 0f), Retro.withAlpha(Retro.MUSTARD, 0f), Retro.withAlpha(Retro.MUSTARD, 0.38f)), floatArrayOf(0f, 0.75f, 1f))
        }
        c.drawCircle(cx, cy, inner, disc)
        if (lv > 0.01f) { warm.alpha = (255 * lv).toInt(); c.drawCircle(cx, cy, inner, warm) }
        rim.strokeWidth = 1.2f * d
        c.drawCircle(cx, cy, inner, rim)

        // The tail sweeping behind the second's dot, fading in as it starts.
        if (total > 0 && lv > 0.01f) {
            turn.setRotate(sec * 6f - 90f, cx, cy)
            sweep!!.setLocalMatrix(turn)
            tail.shader = sweep
            tail.alpha = (255 * lv).toInt()
            tail.strokeWidth = 14 * d
            rf.set(cx - (r - 8 * d), cy - (r - 8 * d), cx + (r - 8 * d), cy + (r - 8 * d))
            c.drawArc(rf, sec * 6f - 90f - 90f, 90f, false, tail)
        }

        for (i in 0 until 60) {
            val ca = COS[i]; val sa = SIN[i]
            val long = i % 5 == 0
            val lit = total > 0 && i <= sec.toInt()
            val unlit = Retro.withAlpha(Retro.INK, if (long) 0.36f else 0.14f)
            tick.color = if (lit) Retro.withAlpha(Retro.MUSTARD, (if (long) 0.95f else 0.7f) * (0.55f + 0.45f * lv)) else unlit
            if (lit && out < 1f) tick.color = Retro.blend(unlit, tick.color, out)
            // Arriving, the ticks come in round the face, one after another, each easing in.
            val tf = if (rv < 1f) Ticks.arrive(rv, i) else 1f
            if (tf < 1f) tick.color = Retro.withAlpha(tick.color, tf)
            tick.strokeWidth = (if (long) 2.4f else 1.6f) * d
            val r1 = r - (if (long) 16 else 10) * d
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r, cy + sa * r, tick)
        }

        // The minutes of this hour: a thin teal ring that grows from nothing (and fades in with it).
        val minutes = (total % 3_600_000L) / 60_000f
        val ir = r - 30 * d
        val deg = minutes / 60f * 360f
        if (deg > 0.3f) {
            ring.strokeWidth = 3f * d
            ring.strokeCap = Paint.Cap.BUTT
            ring.color = Retro.withAlpha(Retro.TEAL, 0.75f * (deg / 8f).coerceAtMost(1f) * (0.5f + 0.5f * lv) * out)
            rf.set(cx - ir, cy - ir, cx + ir, cy + ir)
            c.drawArc(rf, -90f, deg, false, ring)
        }

        if (total > 0) {
            // Resetting, the dot fades where it is, its size easing down with it (no pop).
            val fade = out
            val a = Math.toRadians(sec * 6.0 - 90.0)
            val dx = cx + cos(a).toFloat() * (r + 1 * d)
            val dy = cy + sin(a).toFloat() * (r + 1 * d)
            val fl = flash.value.coerceIn(0f, 1f)
            // A soft light round it, brighter while running and on a lap.
            glow.color = Retro.withAlpha(Retro.MUSTARD, (0.1f + 0.12f * fl) * lv * fade)
            c.drawCircle(dx, dy, (14 + 8 * fl) * d, glow)
            glow.color = Retro.withAlpha(Retro.MUSTARD, 0.16f * lv * fade)
            c.drawCircle(dx, dy, 10 * d, glow)
            dot.color = Retro.withAlpha(Retro.blend(Retro.withAlpha(Retro.INK, 0.6f), Retro.MUSTARD, 0.35f + 0.65f * lv), fade)
            c.drawCircle(dx, dy, 5.5f * d * (0.6f + 0.4f * fade), dot)
        }

        // The time: minutes and seconds big, hundredths smaller beside them (written into kept letters,
        // so a running stopwatch makes nothing new each frame; sized again only when it gains a digit).
        // Resetting, the time it showed drifts up a little as it fades, and 0:00.00 rises into its place, the two
        // passing each other softly in the middle.
        val showing = if (winding && out < 0.5f) 0L else total
        val ta = if (!winding) 1f else if (out >= 0.5f) ease((out - 0.4f) / 0.6f) else ease((0.6f - out) / 0.6f)
        val drift = if (!winding) 0f else if (out >= 0.5f) -(1f - ta) * 6 * d else (1f - ta) * 6 * d
        val n = clockInto(mainBuf, showing)
        csBuf[1] = '0' + ((showing.coerceAtLeast(0L) / 100) % 10).toInt()
        csBuf[2] = '0' + ((showing.coerceAtLeast(0L) / 10) % 10).toInt()
        big.typeface = Fonts.display
        big.color = Retro.withAlpha(if (showing == 0L) Retro.withAlpha(Retro.INK, 0.55f) else Retro.INK, ta)
        if (n != sizedFor || r != sizedR) {
            sizedFor = n; sizedR = r
            big.textSize = (r * 0.38f).coerceAtMost(60 * d)
            while (bigCells.width(big, mainBuf, n) * 1.4f > r * 1.45f && big.textSize > 20 * d) big.textSize -= 2 * d
            size = big.textSize
        }
        big.textSize = size
        val mw = bigCells.width(big, mainBuf, n)
        big.textSize = size * 0.5f
        val cw = csCells.width(big, csBuf, 3)
        // Centred on the time's width for its number of digits, so a ticking time never moves sideways.
        val x0 = cx - (mw + cw) / 2f
        val base = cy + size * 0.32f + drift
        big.textSize = size
        bigCells.draw(c, big, mainBuf, n, x0, base)
        big.textSize = size * 0.5f
        big.color = Retro.withAlpha(Retro.DIM, ta)
        csCells.draw(c, big, csBuf, 3, x0 + mw, base)

        small.textSize = 13 * d
        small.color = if (total == 0L && !winding) Retro.MUSTARD else Retro.DIM
        if (winding) {
            // The line under it goes with the time: what it said fading out, "Tap to start" fading in.
            small.color = Retro.withAlpha(if (showing == 0L) Retro.MUSTARD else Retro.DIM, ta)
            c.drawText(if (showing == 0L) "Tap to start" else fromUnder, cx, base - drift + 30 * d, small)
        } else if (s.laps.isNotEmpty()) {
            // "Lap 3 · 0:12.48": the words kept, only the lap's time written each frame.
            if (lapWordsFor != s.laps.size) { lapWordsFor = s.laps.size; lapWords = "Lap ${s.laps.size + 1} · " }
            val lap = total - s.laps.last()
            var m = clockInto(lapBuf, lap)
            lapBuf[m++] = '.'
            lapBuf[m++] = '0' + ((lap.coerceAtLeast(0L) / 100) % 10).toInt()
            lapBuf[m++] = '0' + ((lap.coerceAtLeast(0L) / 10) % 10).toInt()
            val ww = small.measureText(lapWords)
            small.textAlign = Paint.Align.LEFT
            val tw = smallCells.width(small, lapBuf, m)
            c.drawText(lapWords, cx - (ww + tw) / 2f, base + 30 * d, small)
            smallCells.draw(c, small, lapBuf, m, cx - (ww + tw) / 2f + ww, base + 30 * d)
            small.textAlign = Paint.Align.CENTER
        } else {
            val under = when {
                total == 0L -> "Tap to start"
                s.running -> "Tap to pause"
                else -> "Paused · tap to go on"
            }
            c.drawText(under, cx, base + 30 * d, small)
        }
        if ((s.running || moving) && isShown) postInvalidateOnAnimation() else clock.rest()
    }

    private fun ease(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
}

/**
 * The newest laps, in a panel of fixed height (so the page never moves): each lap's own time and the
 * time at it, the fastest teal and the slowest brick once there are 3. A new lap slides in at the top,
 * pushing the others down; the 4th fades out at the bottom. Tap it for every lap.
 */
@SuppressLint("ViewConstructor")
class LapsView(ctx: Context) : View(ctx) {
    companion object { const val ROWS = 4 }
    private val d = resources.displayMetrics.density
    private val rowH = 40 * d
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private var laps: List<Long> = emptyList()
    private var splits: List<Long> = emptyList()
    private var ext: Pair<Int, Int>? = null
    private val slide = Motion.sheet(0f)
    private var run: Motion.Runner? = null

    private val glass = Glass(22 * d, d)
    /** The panel's glass fades in with the first lap and out on reset (the place is kept either way). */
    private val shown = Motion.text(0f)
    private var shownRun: Motion.Runner? = null

    init {
        isClickable = true
        Ui.pressable(this, 0.98f)
    }

    /** Reset: the old laps stay drawn, fading out with the glass. */
    private var leaving = false

    fun set(s: Stopwatch, animate: Boolean) {
        val want = if (s.laps.isEmpty()) 0f else 1f
        if (s.laps.isEmpty() && laps.isNotEmpty() && animate && Motion.on) {
            leaving = true
            shownRun?.cancel()
            shown.to(0f)
            shownRun = Motion.run(this, shown, { invalidate() }, { leaving = false; laps = emptyList(); splits = emptyList(); ext = null; invalidate() })
            contentDescription = "No laps yet"
            return
        }
        leaving = false
        if (shown.target != want) {
            shownRun?.cancel()
            shown.to(want)
            if (!animate || !Motion.on) { shown.snap(want); invalidate() }
            else shownRun = Motion.run(this, shown, { invalidate() })
        }
        val added = s.laps.size == laps.size + 1 && laps.isNotEmpty() || (laps.isEmpty() && s.laps.size == 1)
        laps = s.laps.toList()
        splits = s.splits()
        ext = s.extremes()
        contentDescription = if (laps.isEmpty()) "No laps yet" else "${laps.size} laps" + if (laps.size > ROWS) ". Tap for all" else ""
        if (animate && added && Motion.on) {
            run?.cancel()
            slide.snap(1f)
            slide.to(0f)
            run = Motion.run(this, slide, { invalidate() })
        } else invalidate()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (ROWS * rowH + 16 * d).toInt())

    override fun onDraw(c: Canvas) {
        val padX = 18 * d
        val top = 8 * d
        // The glass, drawn here so it can fade as a whole.
        val g = shown.value.coerceIn(0f, 1f)
        if (g > 0.01f) {
            glass.setBounds(0, 0, width, height)
            if (g < 0.99f) { c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * g).toInt()); glass.draw(c); c.restore() }
            else glass.draw(c)
        }
        if (laps.isEmpty()) return
        val k0 = slide.value
        c.save()
        c.clipRect(0f, top, width.toFloat(), height - top)
        val n = laps.size
        for (k in 0..ROWS) {
            val i = n - 1 - k
            if (i < 0) break
            // The newest comes in from above; the one pushed past the 4th fades away under it.
            val y = top + (k - k0) * rowH
            val a = when (k) { 0 -> 1f - k0; ROWS -> k0; else -> 1f }.coerceIn(0f, 1f) * (if (leaving) g else 1f)
            if (a <= 0.01f) continue
            val mid = y + rowH / 2f + 5 * d
            val color = when (i) { ext?.first -> Retro.TEAL; ext?.second -> Retro.BRICK; else -> Retro.INK }
            words.textAlign = Paint.Align.LEFT
            words.typeface = Fonts.body
            words.textSize = 14 * d
            words.color = Retro.withAlpha(Retro.DIM, a)
            c.drawText("Lap ${i + 1}", padX, mid, words)
            val mark = when (i) { ext?.first -> "fastest"; ext?.second -> "slowest"; else -> "" }
            if (mark.isNotEmpty()) {
                words.typeface = Fonts.bodyMedium
                words.textSize = 12 * d
                words.color = Retro.withAlpha(color, a)
                c.drawText(mark, padX + 62 * d, mid, words)
            }
            words.textAlign = Paint.Align.RIGHT
            words.typeface = Fonts.body
            words.textSize = 13.5f * d
            words.color = Retro.withAlpha(Retro.DIM, a)
            c.drawText(StopwatchRoom.hundredths(laps[i]), width - padX, mid, words)
            words.typeface = Fonts.bodyMedium
            words.textSize = 16 * d
            words.color = Retro.withAlpha(color, a)
            c.drawText(StopwatchRoom.hundredths(splits[i]), width - padX - 96 * d, mid, words)
            // A hair between rows.
            if (k > 0) {
                words.color = Retro.withAlpha(Retro.INK, 0.06f * a)
                c.drawRect(padX, y, width - padX, y + 1 * d, words)
            }
        }
        c.restore()
    }
}

/** Where each of the 60 ticks points, worked out once. */
private val COS = FloatArray(60) { cos(Math.toRadians(it * 6.0 - 90.0)).toFloat() }
private val SIN = FloatArray(60) { sin(Math.toRadians(it * 6.0 - 90.0)).toFloat() }
