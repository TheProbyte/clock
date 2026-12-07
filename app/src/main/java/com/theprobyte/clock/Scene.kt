package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.sin

/**
 * The living sky behind home, one per room, softly moving under the words and cards:
 * - alarms: the sky of the hour (dawn's rose, a clear day, dusk, and stars at night), clouds drifting by day;
 * - weather: the weather outside (the sun's rays turning, clouds, rain, snow, fog, a storm's flashes, a clear night's stars and moon);
 * - stopwatch: rings going out from the face, quicker while it runs;
 * - timers: embers rising, more of them while a timer runs;
 * - world clock: the northern lights.
 * Going to another room, one sky fades into the next. It moves only while home is on top and the phone
 * allows animation, and it rests: left untouched for [REST_MS], or with a sheet or menu over it (or the
 * shade pulled down), it eases to a stop and draws nothing more until it's touched again ([nudge]); a
 * running stopwatch or timer keeps its own room's sky moving. What it's drawn from is [Sky] (Sky.kt, no
 * rooms in it); here is only which pieces make which room, and when to draw.
 */
@SuppressLint("ViewConstructor")
class Scene(ctx: Context, private val screen: Screen, private val focusOf: (Int) -> View? = { null }) : View(ctx) {
    private val d = resources.displayMetrics.density
    private var now = 0
    private var was = -1
    /** 0 → 1 as the sky of [now] comes in over the one [was]. */
    private val k = Motion.text(1f)
    /** The whole sky, fading in the first time home opens. */
    private val shown = Motion.bloom(0f)
    private val clock = Motion.Clock()
    /** How lively the stopwatch's rings and the timers' embers are (0 still, 1 running), easing between the two. */
    private val watchLive = Motion.gentle(-1f)
    private val timersLive = Motion.gentle(-1f)
    /** Where the rings and the embers are in their rise: carried on at the speed of the moment, so a change of speed never jumps. */
    private var ringPhase = 0f
    private var emberPhase = 0f
    /** The sky's own time, in seconds: it runs only while the sky moves (slowing as it comes to rest), so waking never jumps. */
    private var time = 0.0
    /** How much it's moving: 1 awake, easing to 0 at rest. */
    private val live = Motion.gentle(1f)
    private var touchedAt = SystemClock.uptimeMillis()
    /** At rest it still looks at the clock now and then (the hour's light moves on), one frame at a time. */
    private val glance = Runnable { invalidate() }

    /** The things it's drawn from. */
    private val kit = Sky(d)
    private val at = IntArray(2)
    private val me = IntArray(2)

    // What the sky shows, looked at again once a second (not every frame).
    private var lookedAt = 0L
    private var hour = 12f
    private var sky = Weather.Sky.CLEAR
    private var day = true
    private var running = false
    private var timersRunning = false
    /** The alarm editor's sky: the light of the hour being set, rather than now's. */
    private var fixedHour: Float? = null

    fun hourIs(h: Float) {
        fixedHour = h
        hour = h
        touchedAt = SystemClock.uptimeMillis()
        invalidate()
    }

    /** Touched (or something on the screen changed): a resting sky moves again. */
    fun nudge() {
        val resting = live.target == 0f
        touchedAt = SystemClock.uptimeMillis()
        if (resting) go()
    }

    fun start(room: Int) {
        now = room
        was = -1
        k.snap(1f)
        if (!Motion.on) shown.snap(1f) else { shown.snap(0f); shown.to(1f) }
        look(true)
        go()
    }

    /** Another room: its sky fades in over this one. */
    fun to(room: Int) {
        if (room == now) return
        was = now
        now = room
        look(true)
        if (!Motion.on) { k.snap(1f); was = -1 } else { k.snap(0f); k.to(1f) }
        go()
    }

    fun go() { touchedAt = SystemClock.uptimeMillis(); clock.rest(); postInvalidateOnAnimation() }

    /** The room a swipe is bringing in, [f] of the way (0 to 1): its sky shows through this one's as much. */
    private var other = -1
    private var otherK = 0f

    fun blend(room: Int, f: Float) {
        if (room != other) { other = room; look(true) }
        otherK = if (room < 0) 0f else f
        if (room >= 0) { was = -1; k.snap(1f) }
        invalidate()
    }

    /** The swipe landed on [room]: its sky is the one now. */
    fun commit(room: Int) {
        now = room
        other = -1
        otherK = 0f
        was = -1
        k.snap(1f)
        look(true)
        go()
    }

    private fun look(force: Boolean) {
        val ms = SystemClock.uptimeMillis()
        if (!force && ms - lookedAt < 1000L) return
        lookedAt = ms
        val lt = LocalTime.now()
        hour = fixedHour ?: (lt.hour + lt.minute / 60f)
        Weather.forecast(context)?.let { f -> sky = Weather.sky(f.now.code); day = f.now.day } ?: run {
            sky = Weather.Sky.PARTLY; day = hour in 6.5f..19.5f
        }
        val watch = Store.stopwatch(context).running
        val timing = Store.timers(context).any { it.running || it.ringing }
        running = watch
        timersRunning = timing
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = kit.size(w, h)

    override fun onDraw(c: Canvas) {
        if (width == 0) return
        look(false)
        val dt = clock.dt()
        val nowMs = clock.nowMs
        val a = k.step(dt, nowMs)
        val b = shown.step(dt, nowMs)
        if (!a && was >= 0 && k.value >= 1f) was = -1
        // On top and allowed to move at all; and awake: touched lately (or something in this room is running),
        // nothing over it, the window in front.
        val onTop = isShown && screen.host.top() === screen
        val alive = Motion.on && onTop
        val busy = (running && (now == 2 || other == 2)) || (timersRunning && (now == 3 || other == 3))
        val awake = alive && hasWindowFocus() && !covered() && (busy || SystemClock.uptimeMillis() - touchedAt < REST_MS)
        live.to(if (awake) 1f else 0f)
        val easing = live.step(dt, nowMs)
        val lv = live.value.coerceIn(0f, 1f)
        val step = dt.coerceAtMost(0.1f) * lv
        time += step
        val t = time.toFloat()
        val all = shown.value.coerceIn(0f, 1f)
        if (watchLive.value < 0f) watchLive.snap(if (running) 1f else 0f) else watchLive.to(if (running) 1f else 0f)
        if (timersLive.value < 0f) timersLive.snap(if (timersRunning) 1f else 0f) else timersLive.to(if (timersRunning) 1f else 0f)
        watchLive.step(dt, nowMs); timersLive.step(dt, nowMs)
        ringPhase = (ringPhase + step * (0.06f + 0.1f * watchLive.value.coerceIn(0f, 1f))) % 1000f
        emberPhase = (emberPhase + step * (0.6f + 0.4f * timersLive.value.coerceIn(0f, 1f))) % 1000f
        if (c.isHardwareAccelerated) {
            // Drawn once into a node: shown here, and again small, blurred and dimmed for the frosted panels over it.
            skyNode.setPosition(0, 0, width, height)
            val sc = skyNode.beginRecording()
            sky(sc, t, all)
            skyNode.endRecording()
            c.drawRenderNode(skyNode)
            frost.update(skyNode)
        } else sky(c, t, all)
        removeCallbacks(glance)
        if (alive && (awake || easing) || a || b) postInvalidateOnAnimation()
        else {
            clock.rest()
            if (onTop) postDelayed(glance, GLANCE_MS)
        }
    }

    /** A sheet or a menu open over this screen: the sky under it is dimmed and soft anyway. */
    private fun covered(): Boolean {
        val p = parent as? ViewGroup ?: return false
        for (i in p.childCount - 1 downTo 0) { val v = p.getChildAt(i); if (v is Sheet || v is MenuPop) return true }
        return false
    }

    // Whatever comes or goes over the screen (a sheet, a menu), and the window coming back in front, wake it to look again.
    private val comings = object : ViewGroup.OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View?, child: View?) { if (child is Sheet || child is MenuPop) invalidate() }
        override fun onChildViewRemoved(parent: View?, child: View?) { if (child is Sheet || child is MenuPop) go() }
    }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has) go()
    }

    private val skyNode = android.graphics.RenderNode("sky")
    /** This sky, small, blurred and dimmed, for the frosted panels over it. */
    private val frost = Frost(this)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Frost.add(frost)
        (parent as? ViewGroup)?.setOnHierarchyChangeListener(comings)
    }

    private fun sky(c: Canvas, t: Float, all: Float) {
        if (other >= 0) {
            draw(c, now, t, all * (1f - otherK))
            draw(c, other, t, all * otherK)
        } else {
            if (was >= 0) draw(c, was, t, all * (1f - k.value.coerceIn(0f, 1f)))
            draw(c, now, t, all * (if (was >= 0) k.value.coerceIn(0f, 1f) else 1f))
        }
    }

    override fun onDetachedFromWindow() {
        Frost.remove(frost)
        removeCallbacks(glance)
        (parent as? ViewGroup)?.setOnHierarchyChangeListener(null)
        super.onDetachedFromWindow()
    }

    private fun draw(c: Canvas, room: Int, t: Float, a: Float) {
        if (a <= 0.004f) return
        when (room) {
            0 -> alarms(c, t, a)
            1 -> weather(c, t, a)
            2 -> ripples(c, t, a)
            3 -> embers(c, t, a)
            else -> aurora(c, t, a)
        }
    }

    // ---------------------------------------------------------------- each room, from the kit's pieces

    private fun alarms(c: Canvas, t: Float, a: Float) {
        val h = hour
        kit.hourWash(c, h, 0.34f * a)
        val dark = kit.dark(h)
        if (dark > 0f) kit.stars(c, t, a * dark, 46, 0.5f)
        if (dark < 1f) kit.drift(c, t, a * (1f - dark), 3, Retro.INK, 0.045f, 0.2f)
        // The alarm editor: the sun (or the moon) where it'll be at the time being set, small, on an arc in the
        // top right corner beside the title, clear of the dial (whose own knob is the sun or moon too).
        if (fixedHour != null) {
            val left = width * 0.56f
            val span = width * 0.36f
            val ground = 104 * d
            val rise = 52 * d
            val p = (h - 6f) / 12f
            if (p > -0.08f && p < 1.08f) {
                val q = p.coerceIn(0f, 1f)
                val x = left + span * p
                val y = ground - rise * sin(PI.toFloat() * q)
                val up = (minOf(p + 0.08f, 1.08f - p) / 0.2f).coerceIn(0f, 1f)
                kit.smallSun(c, x, y, sin(PI.toFloat() * q), a * up)
            } else {
                val q = (((h - 18f) + 24f) % 24f) / 12f
                val x = left + span * q
                val y = ground - rise * sin(PI.toFloat() * q.coerceIn(0f, 1f))
                kit.moon(c, a, x, y, 0.65f)
            }
        }
    }

    private fun weather(c: Canvas, t: Float, a: Float) {
        val tone = when (sky) {
            Weather.Sky.CLEAR -> if (day) Sky.CLEAR_DAY else Sky.CLEAR_NIGHT
            Weather.Sky.PARTLY -> if (day) Sky.PARTLY_DAY else Sky.PARTLY_NIGHT
            Weather.Sky.CLOUD -> Sky.CLOUD
            Weather.Sky.FOG -> Sky.FOG
            Weather.Sky.DRIZZLE, Weather.Sky.RAIN -> Sky.WET
            Weather.Sky.SNOW -> Sky.SNOW
            Weather.Sky.STORM -> Sky.STORM
        }
        kit.wash(c, tone, 0.4f * a)
        when (sky) {
            Weather.Sky.CLEAR -> if (day) kit.sun(c, t, a) else { kit.stars(c, t, a, 70, 0.6f); kit.moon(c, a) }
            Weather.Sky.PARTLY -> {
                if (day) kit.sun(c, t, a) else { kit.stars(c, t, a * 0.7f, 40, 0.5f); kit.moon(c, a) }
                kit.drift(c, t, a, 3, Retro.INK, 0.09f, 0.22f)
            }
            Weather.Sky.CLOUD -> kit.drift(c, t, a, 6, Retro.INK, 0.075f, 0.32f)
            Weather.Sky.FOG -> kit.fog(c, t, a)
            Weather.Sky.DRIZZLE -> { kit.drift(c, t, a, 4, Retro.INK, 0.06f, 0.2f); kit.rain(c, t, a, 34, 0.6f) }
            Weather.Sky.RAIN -> { kit.drift(c, t, a, 5, Retro.INK, 0.06f, 0.2f); kit.rain(c, t, a, 70, 1f) }
            Weather.Sky.SNOW -> { kit.drift(c, t, a, 3, Retro.INK, 0.05f, 0.2f); kit.snow(c, t, a) }
            Weather.Sky.STORM -> { kit.flash(c, t, a); kit.drift(c, t, a, 5, Retro.INK, 0.07f, 0.2f); kit.rain(c, t, a, 80, 1.25f) }
        }
    }

    /** Where the room's main thing is (the stopwatch's face, the timer dial), in this view; else low in the middle. */
    private fun centre(room: Int, out: FloatArray) {
        val v = focusOf(room)
        if (v != null && v.isAttachedToWindow && v.width > 0) {
            v.getLocationInWindow(at); getLocationInWindow(me)
            out[0] = at[0] - me[0] + v.width / 2f
            out[1] = at[1] - me[1] + v.height / 2f
            out[2] = (at[1] - me[1]).toFloat()
        } else { out[0] = width / 2f; out[1] = height * 0.62f; out[2] = height * 0.45f }
    }

    /** The main thing's middle (x, y) and its top. */
    private val mid = FloatArray(3)

    private fun ripples(c: Canvas, t: Float, a: Float) {
        kit.wash(c, Sky.DEEP_TEAL, 0.26f * a)
        centre(2, mid)
        val lv = watchLive.value.coerceIn(0f, 1f)
        kit.soft(c, mid[0], mid[1], 220 * d, Retro.MUSTARD, (0.035f + 0.035f * lv) * a)
        kit.rings(c, mid[0], mid[1], ringPhase, lv, a)
        kit.stars(c, t, a * 0.5f, 24, 0.4f)
    }

    private fun embers(c: Canvas, t: Float, a: Float) {
        kit.wash(c, Sky.EMBER, 0.3f * a)
        centre(3, mid)
        val hk = timersLive.value.coerceIn(0f, 1f)
        // They die out at the dial's top, never over the timers above it, and stay clear of the dial itself.
        val dialR = (mid[1] - mid[2] - 14 * d).coerceAtLeast(0f)
        kit.embers(c, t, emberPhase, hk, mid[0], mid[1], dialR, mid[2] + 10 * d, a)
        kit.soft(c, mid[0], mid[1], 200 * d, Retro.ORANGE, (0.03f + 0.03f * hk) * a)
    }

    private fun aurora(c: Canvas, t: Float, a: Float) {
        kit.wash(c, Sky.POLAR, 0.36f * a)
        kit.stars(c, t, a * 0.8f, 50, 0.55f)
        kit.ribbons(c, t, a)
    }

    private companion object {
        /** Untouched this long, the sky comes to rest. */
        const val REST_MS = 20_000L
        const val GLANCE_MS = 20_000L
    }
}
