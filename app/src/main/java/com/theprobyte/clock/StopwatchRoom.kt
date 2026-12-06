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
 * The stopwatch: tap its face to start, tap again to pause. Under it the laps (the newest 4, sliding in
 * from the top; the fastest teal, the slowest brick once there are 3; tap for them all), then Lap or
 * Reset and Start or Pause, always in the same places, so nothing on the page moves as it starts and
 * stops. It carries on in the background, with a notification (Lap, Pause), and after a restart.
 */
class StopwatchRoom(home: HomeScreen) : Room(home) {
    override val title = "Stopwatch"
    private var face: WatchFace? = null
    private var laps: LapsView? = null
    private var side: LensButton? = null
    private var main: LensButton? = null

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

    /** Start or pause (the face, the button, Android's own). */
    private fun toggle() {
        val e = SystemClock.elapsedRealtime()
        val was = watch().running
        Store.editStopwatch(ctx) { s -> if (s.running) s.pause(e) else s.start(e) }
        face?.pulse(!was)
    }

    override fun create(v: View) = toggle()

    override fun gone() { face = null; laps = null; side = null; main = null }

    override fun build(into: LinearLayout) {
        val f = WatchFace(ctx)
        face = f
        f.setOnClickListener { Buzz.buzz(it, Buzz.Kind.CONFIRM); toggle() }
        into.addView(f, Ui.lp(bottom = (10 * d).toInt()))

        val l = LapsView(ctx)
        laps = l
        l.setOnClickListener { allLaps() }
        into.addView(l, Ui.lp(bottom = (12 * d).toInt()))

        val row = Ui.hbox(ctx)
        val sideB = Ui.button(ctx, "Lap", glyph = Glyphs.G.FLAG) { sidePressed() }
        val mainB = Ui.button(ctx, "Start", filled = true) { toggle() }
        mainB.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        side = sideB
        main = mainB
        row.addView(sideB, LinearLayout.LayoutParams(0, (54 * d).toInt(), 1f))
        row.addView(mainB, LinearLayout.LayoutParams(0, (54 * d).toInt(), 1f).apply { leftMargin = (10 * d).toInt() })
        into.addView(row, Ui.lp(bottom = (4 * d).toInt()))
        update(false)
    }

    override fun update(): Boolean { update(true); return face != null }

    private fun update(animate: Boolean) {
        val s = watch()
        face?.invalidate()
        laps?.set(s, animate)
        val sideB = side ?: return
        val mainB = main ?: return
        val sideWords = if (!s.running && s.before > 0L) "Reset" else "Lap"
        val sideGlyph = if (sideWords == "Reset") Glyphs.G.RESTORE else Glyphs.G.FLAG
        val usable = s.running || s.before > 0L
        retell(sideB, sideWords, animate) { sideB.glyph = sideGlyph }
        sideB.isEnabled = usable
        sideB.animate().setStartDelay(0).alpha(if (usable) 1f else 0.38f).setDuration(if (animate) 180L else 0L).start()
        retell(mainB, if (s.running) "Pause" else if (s.before > 0L) "Go on" else "Start", animate) {}
        mainB.contentDescription = mainB.text
    }

    /** New words fade through (no jump: the button keeps its place and size). */
    private fun retell(b: LensButton, words: String, animate: Boolean, also: () -> Unit) {
        if (b.text.toString() == words) return
        if (!animate || !Motion.on) { b.text = words; also(); b.invalidate(); return }
        b.animate().setStartDelay(0).scaleX(0.96f).scaleY(0.96f).setDuration(90L).withEndAction {
            b.text = words; also(); b.invalidate()
            b.animate().setStartDelay(0).scaleX(1f).scaleY(1f).setDuration(160L).start()
        }.start()
    }

    private fun sidePressed() {
        val s = watch()
        val e = SystemClock.elapsedRealtime()
        if (s.running) Store.editStopwatch(ctx) { it.lap(e) }
        else if (s.before > 0L) {
            val kept = Stopwatch.fromJson(s.toJson())
            Store.editStopwatch(ctx) { it.reset() }
            host.undo.show("Stopwatch reset") { Store.editStopwatch(ctx) { w -> w.before = kept.before; w.laps.clear(); w.laps.addAll(kept.laps) } }
        }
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
 * The stopwatch's face, a button in itself: 60 ticks lighting round as the seconds go, a mustard tail
 * sweeping behind the second's dot, the minutes of the hour as a thin teal ring inside, the time big in
 * the middle (hundredths smaller) and this lap or what a tap does under it. A ring spreads out from the
 * middle when it starts or stops. Redrawn every frame only while it runs.
 */
@SuppressLint("ViewConstructor")
class WatchFace(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tail = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val well = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private var sweep: SweepGradient? = null
    private var sweepFor = 0f
    private val turn = android.graphics.Matrix()
    private val wave = Motion.settle(1f)
    private var waveRun: Motion.Runner? = null
    private var waveStart = true

    init {
        contentDescription = "Stopwatch. Tap to start or pause"
        Ui.pressable(this, 0.97f)
    }

    /** The ring that spreads out as it starts ([starting]) or stops. */
    fun pulse(starting: Boolean) {
        waveStart = starting
        waveRun?.cancel()
        if (!Motion.on) return
        wave.snap(0f)
        wave.to(1f)
        waveRun = Motion.run(this, wave, { invalidate() })
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, minOf(width, (300 * d).toInt()))
    }

    override fun onDraw(c: Canvas) {
        val s = Store.stopwatch(context)
        val e = SystemClock.elapsedRealtime()
        val total = s.total(e)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 12 * d
        val sec = (total % 60_000L) / 1000f

        // A soft well behind it all, a shade lighter while it runs.
        well.color = Retro.withAlpha(Retro.INK, if (s.running) 0.05f else 0.035f)
        c.drawCircle(cx, cy, r - 22 * d, well)

        // The spreading ring from a start or stop.
        val k = wave.value
        if (k < 1f) {
            ring.strokeWidth = 2f * d
            ring.color = Retro.withAlpha(if (waveStart) Retro.MUSTARD else Retro.INK, 0.5f * (1f - k))
            c.drawCircle(cx, cy, (r - 22 * d) * (0.55f + 0.45f * k), ring)
        }

        // The tail sweeping behind the second's dot (a quarter of the way round, fading).
        if (total > 0) {
            if (sweep == null || sweepFor != r) {
                sweepFor = r
                sweep = SweepGradient(cx, cy, intArrayOf(Retro.withAlpha(Retro.MUSTARD, 0f), Retro.withAlpha(Retro.MUSTARD, 0f), Retro.withAlpha(Retro.MUSTARD, 0.38f)),
                    floatArrayOf(0f, 0.75f, 1f))
            }
            turn.setRotate(sec * 6f - 90f, cx, cy)
            sweep!!.setLocalMatrix(turn)
            tail.shader = sweep
            tail.strokeWidth = 14 * d
            rf.set(cx - (r - 8 * d), cy - (r - 8 * d), cx + (r - 8 * d), cy + (r - 8 * d))
            c.drawArc(rf, sec * 6f - 90f - 90f, 90f, false, tail)
        }

        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90.0)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val long = i % 5 == 0
            val lit = total > 0 && i <= sec.toInt()
            tick.color = if (lit) Retro.withAlpha(Retro.MUSTARD, if (long) 0.95f else 0.7f) else Retro.withAlpha(Retro.INK, if (long) 0.36f else 0.14f)
            tick.strokeWidth = (if (long) 2.4f else 1.6f) * d
            val r1 = r - (if (long) 16 else 10) * d
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r, cy + sa * r, tick)
        }

        // The minutes of this hour, a thin teal ring inside.
        val minutes = ((total % 3_600_000L) / 60_000f)
        val ir = r - 30 * d
        ring.strokeWidth = 3f * d
        ring.color = Retro.withAlpha(Retro.INK, 0.06f)
        c.drawCircle(cx, cy, ir, ring)
        if (minutes > 0f) {
            ring.color = Retro.withAlpha(Retro.TEAL, 0.85f)
            rf.set(cx - ir, cy - ir, cx + ir, cy + ir)
            c.drawArc(rf, -90f, minutes / 60f * 360f, false, ring)
        }

        if (total > 0) {
            val a = Math.toRadians(sec * 6.0 - 90.0)
            val dx = cx + cos(a).toFloat() * (r + 1 * d)
            val dy = cy + sin(a).toFloat() * (r + 1 * d)
            // A soft light round it: three rings of the accent, fainter outwards.
            glow.color = Retro.withAlpha(Retro.MUSTARD, 0.1f)
            c.drawCircle(dx, dy, 14 * d, glow)
            glow.color = Retro.withAlpha(Retro.MUSTARD, 0.16f)
            c.drawCircle(dx, dy, 10 * d, glow)
            dot.color = Retro.MUSTARD
            c.drawCircle(dx, dy, 5.5f * d, dot)
        }

        // The time: minutes and seconds big, hundredths smaller beside them.
        val all = StopwatchRoom.hundredths(total)
        val main = all.substringBeforeLast('.')
        val cs = "." + all.substringAfterLast('.')
        big.typeface = Fonts.display
        big.color = if (total == 0L) Retro.withAlpha(Retro.INK, 0.55f) else Retro.INK
        big.textSize = (r * 0.38f).coerceAtMost(60 * d)
        while (big.measureText(main) * 1.4f > r * 1.45f && big.textSize > 20 * d) big.textSize -= 2 * d
        val mw = big.measureText(main)
        val size = big.textSize
        big.textSize = size * 0.5f
        val cw = big.measureText(cs)
        val x0 = cx - (mw + cw) / 2f
        val base = cy + size * 0.32f
        big.textSize = size
        c.drawText(main, x0, base, big)
        big.textSize = size * 0.5f
        big.color = Retro.DIM
        c.drawText(cs, x0 + mw, base, big)

        small.textSize = 13 * d
        val under = when {
            s.laps.isNotEmpty() -> "Lap ${s.laps.size + 1} · " + StopwatchRoom.hundredths(total - s.laps.last())
            total == 0L -> "Tap to start"
            s.running -> "Tap to pause"
            else -> "Paused · tap to go on"
        }
        small.color = if (total == 0L) Retro.MUSTARD else Retro.DIM
        c.drawText(under, cx, base + 30 * d, small)
        if (s.running && isShown) postInvalidateOnAnimation()
    }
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

    init {
        background = Glass(22 * d, d)
        isClickable = true
        Ui.pressable(this, 0.98f)
    }

    fun set(s: Stopwatch, animate: Boolean) {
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
        if (laps.isEmpty()) {
            words.typeface = Fonts.body
            words.textSize = 14 * d
            words.textAlign = Paint.Align.CENTER
            words.color = Retro.FAINT
            c.drawText("Laps show here", width / 2f, height / 2f + 5 * d, words)
            return
        }
        val k0 = slide.value
        c.save()
        c.clipRect(0f, top, width.toFloat(), height - top)
        val n = laps.size
        for (k in 0..ROWS) {
            val i = n - 1 - k
            if (i < 0) break
            // The newest comes in from above; the one pushed past the 4th fades away under it.
            val y = top + (k - k0) * rowH
            val a = when (k) { 0 -> 1f - k0; ROWS -> k0; else -> 1f }.coerceIn(0f, 1f)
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
