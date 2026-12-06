package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The time, set by turning (the alarm editor): Vault's dial grown to thumb size, two rings. The outer one
 * is the hours (24 round, midnight at the top), the inner one the minutes. Put a thumb on either and turn;
 * minutes carry into the hours as they pass the top. Flicked, it spins on and slows, ticking as it goes,
 * and lands on a whole minute (on a 5 if it was moving fast). The time sits big in the middle.
 */
@SuppressLint("ViewConstructor")
class TimeDial(ctx: Context, hour: Int, minute: Int, private val onChange: (Int, Int) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    /** Minutes since midnight, as a float while it turns (0 until 1440). */
    private var at = (hour * 60 + minute).toFloat()
    val hour get() = (Math.round(at).mod(1440)) / 60
    val minute get() = (Math.round(at).mod(1440)) % 60

    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val rf = RectF()
    private val clock = Motion.Clock()

    /** Which ring the thumb has: 1 the hours, 2 the minutes, 0 none. */
    private var grip = 0
    private var lastAngle = 0f
    private var lastT = 0L
    /** Minutes a second while it spins on after a flick. */
    private var v = 0f
    private var spinning = false
    /** Where a spin lands, eased in to once it's slow. */
    private val land = Motion.settle()
    private var landing = false
    private var lastWhole = Math.round(at)
    private var buzzedAt = 0L
    /** The words under the time ("in 7 h 20 min"), from whoever owns the dial. */
    var under: String = ""
        set(v) { field = v; invalidate() }
    private val h24 = Words.h24(ctx)

    init {
        isClickable = true
        contentDescription = said()
    }

    private fun said() = "Time, " + Words.hm(hour, minute, h24) + ". Turn the outer ring for hours, the inner for minutes"

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val side = minOf(width, (340 * d).toInt())
        setMeasuredDimension(width, side)
    }

    private val cx get() = width / 2f
    private val cy get() = height / 2f
    private val outer get() = minOf(width, height) / 2f - 6 * d

    private fun angleOf(x: Float, y: Float) = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()

    /** Sets the time from outside (a tapped preset); no spin. */
    fun set(h: Int, m: Int) {
        spinning = false; landing = false; v = 0f
        at = (h * 60 + m).toFloat()
        lastWhole = Math.round(at)
        contentDescription = said()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = hypot(e.x - cx, e.y - cy)
                grip = when {
                    r > outer * 0.72f && r < outer + 24 * d -> 1
                    r > outer * 0.36f -> 2
                    else -> 0
                }
                if (grip == 0) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                spinning = false; landing = false; v = 0f
                lastAngle = angleOf(e.x, e.y)
                lastT = System.nanoTime()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (grip == 0) return false
                val a = angleOf(e.x, e.y)
                var da = a - lastAngle
                if (da > 180f) da -= 360f
                if (da < -180f) da += 360f
                lastAngle = a
                // Hours: 15 degrees each. Minutes: 6 degrees each.
                val dm = if (grip == 1) da / 15f * 60f else da / 6f
                at += dm
                val t = System.nanoTime()
                val dt = ((t - lastT) / 1e9f).coerceAtLeast(0.004f)
                lastT = t
                v = v * 0.6f + (dm / dt) * 0.4f
                moved()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (grip == 0) return false
                val fast = kotlin.math.abs(v)
                grip = 0
                if (fast > 40f) { spinning = true; clock.rest() }
                else settle(false)
                invalidate()
            }
        }
        return true
    }

    /** Lands on a whole minute (a 5 after a fast spin). */
    private fun settle(fromSpin: Boolean) {
        spinning = false
        v = 0f
        val step = if (fromSpin) 5 else 1
        val goal = Math.round(at / step) * step.toFloat()
        land.snap(at)
        land.to(goal)
        landing = true
        clock.rest()
    }

    private fun moved() {
        val whole = Math.round(at)
        if (whole != lastWhole) {
            lastWhole = whole
            val now = System.currentTimeMillis()
            if (now - buzzedAt > 28L) { Buzz.buzz(this, Buzz.Kind.TICK); buzzedAt = now }
            onChange(hour, minute)
            contentDescription = said()
        }
    }

    override fun onDraw(c: Canvas) {
        var moving = false
        val dt = clock.dt()
        if (spinning) {
            at += v * dt
            // Slows like a heavy dial: fast at first, then gently.
            v *= Math.pow(0.12, dt.toDouble()).toFloat()
            moved()
            if (kotlin.math.abs(v) < 30f) settle(true)
            moving = true
        }
        if (landing) {
            val still = !land.step(dt, System.nanoTime())
            at = land.value
            moved()
            if (still) { landing = false; at = land.target; moved() } else moving = true
        }
        val o = outer
        val hourR = o - 18 * d
        val minR = o * 0.58f
        // The hours' ring: 24 ticks, every 6 named.
        ring.strokeWidth = 34 * d
        ring.color = Retro.withAlpha(Retro.INK, if (grip == 1) 0.09f else 0.05f)
        c.drawCircle(cx, cy, hourR, ring)
        ring.strokeWidth = 30 * d
        ring.color = Retro.withAlpha(Retro.INK, if (grip == 2) 0.09f else 0.05f)
        c.drawCircle(cx, cy, minR, ring)
        small.textSize = 11 * d
        for (i in 0 until 24) {
            val a = Math.toRadians(i * 15.0 - 90.0)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            if (i % 6 == 0) {
                small.color = Retro.DIM
                val label = if (h24) i.toString().padStart(2, '0') else when (i) { 0 -> "12a"; 6 -> "6a"; 12 -> "12p"; else -> "6p" }
                c.drawText(label, cx + ca * hourR, cy + sa * hourR + 4 * d, small)
            } else {
                tick.color = Retro.withAlpha(Retro.INK, 0.25f)
                tick.strokeWidth = 2 * d
                c.drawPoint(cx + ca * hourR, cy + sa * hourR, tick)
            }
        }
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90.0)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val long = i % 5 == 0
            tick.color = Retro.withAlpha(Retro.INK, if (long) 0.36f else 0.16f)
            tick.strokeWidth = (if (long) 2f else 1.4f) * d
            val r1 = minR - (if (long) 8 else 5) * d
            val r2 = minR + (if (long) 8 else 5) * d
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r2, cy + sa * r2, tick)
        }
        // Where it's set: a mustard knob on each ring (the minutes' knob turns smoothly while it moves).
        val m = ((at % 1440f) + 1440f) % 1440f
        val ha = Math.toRadians((m / 60f) * 15.0 - 90.0)
        val ma = Math.toRadians((m % 60f) * 6.0 - 90.0)
        ring.strokeWidth = 4 * d
        ring.strokeCap = Paint.Cap.ROUND
        ring.color = Retro.withAlpha(Retro.MUSTARD, 0.55f)
        rf.set(cx - minR, cy - minR, cx + minR, cy + minR)
        c.drawArc(rf, -90f, (m % 60f) * 6f, false, ring)
        knob.color = Retro.MUSTARD
        c.drawCircle(cx + cos(ha).toFloat() * hourR, cy + sin(ha).toFloat() * hourR, (if (grip == 1) 16 else 13) * d, knob)
        c.drawCircle(cx + cos(ma).toFloat() * minR, cy + sin(ma).toFloat() * minR, (if (grip == 2) 14 else 11) * d, knob)
        // The time, big.
        big.typeface = Fonts.display
        big.color = Retro.INK
        big.textSize = (minR * 0.62f).coerceAtMost(64 * d)
        val words = Words.hm(hour, minute, h24, suffix = false)
        c.drawText(words, cx, cy + big.textSize * 0.32f, big)
        small.color = Retro.DIM
        small.textSize = 12.5f * d
        val sub = if (h24) under else Words.ampm(hour) + (if (under.isNotEmpty()) " · $under" else "")
        c.drawText(sub, cx, cy + big.textSize * 0.32f + 22 * d, small)
        if (moving && isShown) postInvalidateOnAnimation() else clock.rest()
    }
}

/** The repeat days: 7 letters in circles, in the week's order; tapped on and off. */
@SuppressLint("ViewConstructor")
class DaysRow(ctx: Context, var days: Int, private val onChange: (Int) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val order = Days.order(Words.weekStart(ctx))
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium }
    /** How lit each day is (0 to 1), and how far it's pushed in under the finger. */
    private val lit = Array(7) { Motion.pop(if (Days.has(days, order[it])) 1f else 0f) }
    private val push = Array(7) { Motion.press() }
    private val clock = Motion.Clock()
    private var moving = false
    /** While a finger sweeps: what each day it passes becomes (on or off), and the last day it was over. */
    private var sweepOn = false
    private var last = -1
    private var downX = 0f
    private var downY = 0f
    private var swept = false

    init {
        isClickable = true
        contentDescription = "Repeats: " + Days.words(days, Words.weekStart(ctx))
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (52 * d).toInt())

    private fun cellAt(x: Float) = (x / (width / 7f)).toInt().coerceIn(0, 6)

    private fun set(i: Int, on: Boolean) {
        val bit = Days.bit(order[i])
        if (Days.has(days, order[i]) == on) return
        days = if (on) days or bit else days and bit.inv()
        lit[i].to(if (on) 1f else 0f)
        Buzz.buzz(this, if (swept) Buzz.Kind.TICK else Buzz.Kind.SOFT)
        contentDescription = "Repeats: " + Days.words(days, Words.weekStart(context))
        onChange(days)
        animateNow()
    }

    private fun animateNow() {
        if (!Motion.on) { lit.forEach { it.snap(it.target) }; push.forEach { it.snap(it.target) }; invalidate(); return }
        if (!moving) { moving = true; clock.rest(); postInvalidateOnAnimation() }
    }

    /**
     * Tap a day to turn it on or off; or put a finger on one and slide across the others: every day
     * passed becomes what the first one became, so Monday to Friday is one sweep.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                swept = false
                last = cellAt(e.x)
                sweepOn = !Days.has(days, order[last])
                push[last].to(1f)
                animateNow()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swept && kotlin.math.abs(e.x - downX) > 8 * d && kotlin.math.abs(e.x - downX) > kotlin.math.abs(e.y - downY)) {
                    swept = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    set(last, sweepOn)
                }
                val i = cellAt(e.x)
                if (swept && i != last && last >= 0) {
                    // Every day between the last and this one (a quick finger can skip one).
                    val step = if (i > last) 1 else -1
                    var k = last
                    while (k != i) { push[k].to(0f); k += step; set(k, sweepOn); push[k].to(1f) }
                    last = i
                    animateNow()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // A tap (not a scroll the page took over) turns the one day.
                if (e.actionMasked == MotionEvent.ACTION_UP && !swept && last >= 0) set(last, sweepOn)
                push.forEach { it.to(0f) }
                last = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                animateNow()
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        if (moving) {
            val dt = clock.dt()
            val now = clock.nowMs
            var still = false
            for (s in lit) if (s.step(dt, now)) still = true
            for (s in push) if (s.step(dt, now)) still = true
            moving = still
            if (moving) postInvalidateOnAnimation()
        }
        val cell = width / 7f
        val r = minOf(cell / 2f - 4 * d, 22 * d)
        t.textSize = 15 * d
        for ((i, day) in order.withIndex()) {
            val x = cell * i + cell / 2f
            val y = height / 2f
            val k = lit[i].value.coerceIn(0f, 1.15f)
            val rr = r * (1f - 0.08f * push[i].value)
            // The ring always; the mustard filling it from the middle as the day turns on.
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.4f * d
            p.color = Retro.withAlpha(Retro.INK, 0.22f * (1f - k.coerceAtMost(1f)))
            c.drawCircle(x, y, rr, p)
            if (k > 0.01f) {
                p.style = Paint.Style.FILL
                p.color = Retro.MUSTARD
                c.drawCircle(x, y, rr * k, p)
            }
            t.color = Retro.blend(Retro.INK, Retro.BG, k.coerceIn(0f, 1f))
            c.drawText(Days.letter(day), x, y + 5 * d, t)
        }
    }
}
