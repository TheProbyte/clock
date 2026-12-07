package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The living sky behind home, one per room, softly moving under the words and cards:
 * - alarms: the sky of the hour (dawn's rose, a clear day, dusk, and stars at night), clouds drifting by day;
 * - weather: the weather outside (the sun's rays turning, clouds, rain, snow, fog, a storm's flashes, a clear night's stars and moon);
 * - stopwatch: rings going out from the face, quicker while it runs;
 * - timers: embers rising, more of them while a timer runs;
 * - world clock: the northern lights.
 * Going to another room, one sky fades into the next. It moves only while home is on top and the phone
 * allows animation; everything in it is worked out from the time, so nothing is made as it draws.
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
    private val t0 = SystemClock.uptimeMillis()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val moonLit = Path()
    private val moonBite = Path()
    private var moonAt = Float.NaN
    private val clouds = arrayOfNulls<Path>(3)
    private val ray = Path()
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
        invalidate()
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

    fun go() { clock.rest(); postInvalidateOnAnimation() }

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

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        // Three clouds, each a few round puffs as one shape (made once per size).
        for (i in 0 until 3) {
            val p = Path()
            val s = (if (i == 0) 1f else if (i == 1) 0.75f else 0.55f) * 46 * d
            val puffs = arrayOf(floatArrayOf(0f, 0f, 1f), floatArrayOf(1.1f, -0.35f, 1.25f), floatArrayOf(2.2f, 0.05f, 0.95f), floatArrayOf(1.2f, 0.35f, 0.9f))
            for (q in puffs) {
                val c = Path()
                c.addCircle(q[0] * s, q[1] * s, q[2] * s, Path.Direction.CW)
                p.op(c, Path.Op.UNION)
            }
            p.op(Path().apply { addRect(-2f * s, 0.75f * s, 4f * s, 3f * s, Path.Direction.CW) }, Path.Op.DIFFERENCE)
            clouds[i] = p
        }
        ray.reset()
        val len = maxOf(w, h) * 0.9f
        val wing = (len * kotlin.math.tan(Math.toRadians(3.2))).toFloat()
        ray.moveTo(0f, 0f); ray.lineTo(len, -wing); ray.lineTo(len, wing); ray.close()
        topFor[0] = 0; topFor[1] = 0
    }

    override fun onDraw(c: Canvas) {
        if (width == 0) return
        look(false)
        val dt = clock.dt()
        val nowMs = clock.nowMs
        val a = k.step(dt, nowMs)
        val b = shown.step(dt, nowMs)
        if (!a && was >= 0 && k.value >= 1f) was = -1
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        val all = shown.value.coerceIn(0f, 1f)
        if (watchLive.value < 0f) watchLive.snap(if (running) 1f else 0f) else watchLive.to(if (running) 1f else 0f)
        if (timersLive.value < 0f) timersLive.snap(if (timersRunning) 1f else 0f) else timersLive.to(if (timersRunning) 1f else 0f)
        watchLive.step(dt, nowMs); timersLive.step(dt, nowMs)
        val step = dt.coerceAtMost(0.1f)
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
        val alive = Motion.on && isShown && screen.host.top() === screen
        if (alive || a || b) postInvalidateOnAnimation() else clock.rest()
    }

    private val skyNode = android.graphics.RenderNode("sky")
    /** This sky, small, blurred and dimmed, for the frosted panels over it. */
    private val frost = Frost(this)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Frost.add(frost)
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

    // ---------------------------------------------------------------- the light at the top

    // Two washes kept, so two skies crossing each other make nothing new each frame.
    private val topFor = IntArray(2)
    private val top = arrayOf(Paint(), Paint())
    private var topNext = 0

    /** A wash of [color] from the top, gone by just over half the way down. */
    private fun wash(c: Canvas, color: Int, a: Float) {
        var i = if (topFor[0] == color) 0 else if (topFor[1] == color) 1 else -1
        if (i < 0) {
            i = topNext; topNext = 1 - topNext
            topFor[i] = color
            top[i].shader = LinearGradient(0f, 0f, 0f, height * 0.62f, color, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        top[i].alpha = (255 * a).toInt()
        c.drawRect(0f, 0f, width.toFloat(), height * 0.62f, top[i])
    }

    private val softGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val softShaders = HashMap<Int, RadialGradient>()
    private val softAt = android.graphics.Matrix()

    /** A glow fading smoothly out from [x], [y] to nothing at [r] (a gradient per colour, made once and placed). */
    private fun soft(c: Canvas, x: Float, y: Float, r: Float, color: Int, a: Float) {
        if (a <= 0.003f || r <= 0f) return
        val solid = color or 0xFF000000.toInt()
        if (softShaders.size > 12 && solid !in softShaders) softShaders.clear()
        val sh = softShaders.getOrPut(solid) {
            RadialGradient(0f, 0f, 1f, intArrayOf(solid, Retro.withAlpha(solid, 0.45f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        softAt.setScale(r, r)
        softAt.postTranslate(x, y)
        sh.setLocalMatrix(softAt)
        softGlow.shader = sh
        softGlow.alpha = (255 * (a * 1.3f).coerceIn(0f, 1f)).toInt()
        c.drawCircle(x, y, r, softGlow)
    }

    private val sunGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sunFor = 0

    private fun sun(c: Canvas, t: Float, a: Float, color: Int, rays: Boolean) {
        val x = width * 0.84f
        val y = height * 0.07f
        val r = width * 0.62f
        if (sunFor != color) {
            sunFor = color
            sunGlow.shader = RadialGradient(0f, 0f, r, Retro.withAlpha(color, 0.42f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        c.save()
        c.translate(x, y)
        sunGlow.alpha = (255 * a).toInt()
        c.drawCircle(0f, 0f, r, sunGlow)
        if (rays) {
            // Slow rays turning round it, each breathing in and out.
            c.rotate(t * 2.2f)
            for (i in 0 until 9) {
                c.save()
                c.rotate(i * 40f + 15f * sin(t * 0.21f + i))
                sunGlow.alpha = (255 * a * (0.18f + 0.16f * sin(t * 0.6f + i * 1.7f))).toInt().coerceAtLeast(0)
                c.drawPath(ray, sunGlow)
                c.restore()
            }
        }
        c.restore()
        // The sun itself, a warm disc with a halo.
        soft(c, x, y, 70 * d, color, 0.12f * a)
        dot.color = Retro.withAlpha(Retro.blend(color, Color.WHITE, 0.35f), 0.85f * a)
        c.drawCircle(x, y, 22 * d, dot)
    }

    private fun stars(c: Canvas, t: Float, a: Float, n: Int, reach: Float) {
        for (i in 0 until n) {
            val x = hash(i, 1) * width
            val y = hash(i, 2) * height * reach
            val tw = 0.5f + 0.5f * sin(t * (0.6f + 1.8f * hash(i, 3)) + hash(i, 4) * 6.28f)
            val far = 1f - y / (height * reach) * 0.6f
            dot.color = Retro.withAlpha(Retro.INK, a * far * (0.18f + 0.62f * tw))
            c.drawCircle(x, y, (0.7f + 1.1f * hash(i, 5)) * d, dot)
        }
    }

    private fun moon(c: Canvas, a: Float) = moon(c, a, width * 0.8f, height * 0.1f)

    private fun moon(c: Canvas, a: Float, x: Float, y: Float, k: Float = 1f) {
        val r = 17 * d * k
        soft(c, x, y, 90 * d * k, Color.parseColor("#9FB4E8"), 0.1f * a)
        // The dark side only just there (as earthshine), so the sky shows through it: never a hole.
        dot.color = Retro.withAlpha(Color.parseColor("#F4EBD8"), 0.06f * a)
        c.drawCircle(x, y, r, dot)
        // The lit crescent: the disc with its shadow cut away (made again only when the moon moves).
        val at = x * 31f + y * 7f + r
        if (at != moonAt) {
            moonAt = at
            moonLit.reset(); moonBite.reset()
            moonLit.addCircle(x, y, r, Path.Direction.CW)
            moonBite.addCircle(x + r * 0.47f, y - r * 0.3f, r * 0.86f, Path.Direction.CW)
            moonLit.op(moonBite, Path.Op.DIFFERENCE)
        }
        dot.color = Retro.withAlpha(Color.parseColor("#F4EBD8"), 0.9f * a)
        c.drawPath(moonLit, dot)
    }

    private fun drift(c: Canvas, t: Float, a: Float, n: Int, tone: Int, strength: Float, reach: Float) {
        for (i in 0 until n) {
            val shape = clouds[i % 3] ?: continue
            val sp = (6f + 10f * hash(i, 11)) * d
            val span = width + 220 * d
            val x = ((t * sp + hash(i, 12) * span) % span) - 160 * d
            val y = height * (0.04f + reach * hash(i, 13)) + 6 * d * sin(t * 0.3f + i)
            fill.shader = null
            fill.color = Retro.withAlpha(tone, a * strength * (0.6f + 0.4f * hash(i, 14)))
            c.save()
            c.translate(x, y)
            c.drawPath(shape, fill)
            c.restore()
        }
    }

    // ---------------------------------------------------------------- each room

    private fun alarms(c: Canvas, t: Float, a: Float) {
        val h = hour
        val night = Color.parseColor("#2A2F6E")
        val dawn = Color.parseColor("#D9725C")
        val noon = Color.parseColor("#3C8DB5")
        val dusk = Color.parseColor("#B4558A")
        val tone = when {
            h < 4.5f -> night
            h < 6.5f -> Retro.blend(night, dawn, (h - 4.5f) / 2f)
            h < 9f -> Retro.blend(dawn, noon, (h - 6.5f) / 2.5f)
            h < 16.5f -> noon
            h < 19f -> Retro.blend(noon, dusk, (h - 16.5f) / 2.5f)
            h < 21.5f -> Retro.blend(dusk, night, (h - 19f) / 2.5f)
            else -> night
        }
        wash(c, tone, 0.34f * a)
        val dark = when { h < 5f || h > 21f -> 1f; h < 7f -> (7f - h) / 2f; h > 19f -> (h - 19f) / 2f; else -> 0f }
        if (dark > 0f) stars(c, t, a * dark, 46, 0.5f)
        if (dark < 1f) drift(c, t, a * (1f - dark), 3, Retro.INK, 0.045f, 0.2f)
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
                val warm = Retro.blend(Color.parseColor("#F08A4B"), Color.parseColor("#F6C453"), sin(PI.toFloat() * q))
                soft(c, x, y, 70 * d, warm, 0.16f * a * up)
                dot.color = Retro.withAlpha(Retro.blend(warm, Color.WHITE, 0.3f), 0.9f * a * up)
                c.drawCircle(x, y, 11 * d, dot)
            } else {
                val q = (((h - 18f) + 24f) % 24f) / 12f
                val x = left + span * q
                val y = ground - rise * sin(PI.toFloat() * q.coerceIn(0f, 1f))
                moon(c, a, x, y, 0.65f)
            }
        }
    }

    private fun weather(c: Canvas, t: Float, a: Float) {
        val tone = when (sky) {
            Weather.Sky.CLEAR -> if (day) Color.parseColor("#E8A33D") else Color.parseColor("#2C3277")
            Weather.Sky.PARTLY -> if (day) Color.parseColor("#D9A048") else Color.parseColor("#2E3566")
            Weather.Sky.CLOUD -> Color.parseColor("#5C6A7C")
            Weather.Sky.FOG -> Color.parseColor("#77706A")
            Weather.Sky.DRIZZLE, Weather.Sky.RAIN -> Color.parseColor("#36668C")
            Weather.Sky.SNOW -> Color.parseColor("#9DB7D2")
            Weather.Sky.STORM -> Color.parseColor("#4A3B78")
        }
        wash(c, tone, 0.4f * a)
        when (sky) {
            Weather.Sky.CLEAR -> if (day) sun(c, t, a, Color.parseColor("#F2B54A"), true) else { stars(c, t, a, 70, 0.6f); moon(c, a) }
            Weather.Sky.PARTLY -> {
                if (day) sun(c, t, a, Color.parseColor("#F2B54A"), true) else { stars(c, t, a * 0.7f, 40, 0.5f); moon(c, a) }
                drift(c, t, a, 3, Retro.INK, 0.09f, 0.22f)
            }
            Weather.Sky.CLOUD -> drift(c, t, a, 6, Retro.INK, 0.075f, 0.32f)
            Weather.Sky.FOG -> fog(c, t, a)
            Weather.Sky.DRIZZLE -> { drift(c, t, a, 4, Retro.INK, 0.06f, 0.2f); rain(c, t, a, 34, 0.6f) }
            Weather.Sky.RAIN -> { drift(c, t, a, 5, Retro.INK, 0.06f, 0.2f); rain(c, t, a, 70, 1f) }
            Weather.Sky.SNOW -> { drift(c, t, a, 3, Retro.INK, 0.05f, 0.2f); snow(c, t, a) }
            Weather.Sky.STORM -> { flash(c, t, a); drift(c, t, a, 5, Retro.INK, 0.07f, 0.2f); rain(c, t, a, 80, 1.25f) }
        }
    }

    private fun rain(c: Canvas, t: Float, a: Float, n: Int, speed: Float) {
        line.shader = null
        line.strokeWidth = 1.3f * d
        val fall = height * 0.75f
        for (i in 0 until n) {
            val sp = (0.55f + 0.5f * hash(i, 21)) * speed
            val q = (t * sp + hash(i, 22)) % 1f
            val y = q * fall
            val x = hash(i, 23) * (width + 60 * d) - y * 0.18f
            val len = (12 + 12 * hash(i, 24)) * d
            line.color = Retro.withAlpha(Color.parseColor("#A9C8E8"), a * 0.32f * (1f - q * 0.8f))
            c.drawLine(x, y, x - len * 0.18f, y + len, line)
        }
    }

    private fun snow(c: Canvas, t: Float, a: Float) {
        val fall = height * 0.8f
        for (i in 0 until 56) {
            val sp = 0.05f + 0.07f * hash(i, 31)
            val q = (t * sp + hash(i, 32)) % 1f
            val y = q * fall
            val x = hash(i, 33) * width + 16 * d * sin(t * (0.5f + hash(i, 34)) + i)
            dot.color = Retro.withAlpha(Color.WHITE, a * 0.6f * (1f - q * 0.7f))
            c.drawCircle(x, y, (1.3f + 2f * hash(i, 35)) * d, dot)
        }
    }

    private fun fog(c: Canvas, t: Float, a: Float) {
        fill.shader = null
        for (i in 0 until 5) {
            val y = height * (0.06f + 0.11f * i)
            val x = width * 0.5f + width * 0.35f * sin(t * (0.05f + 0.03f * i) + i * 2f)
            fill.color = Retro.withAlpha(Retro.INK, a * 0.04f)
            c.save()
            c.scale(4f, 1f, x, y)
            c.drawCircle(x, y, 26 * d, fill)
            c.drawCircle(x, y, 16 * d, fill)
            c.restore()
        }
    }

    private fun flash(c: Canvas, t: Float, a: Float) {
        val period = 6.5f
        val p = t % period
        // Two quick flickers, then dark till the next.
        val f = when {
            p < 0.08f -> p / 0.08f
            p < 0.18f -> 1f - (p - 0.08f) / 0.1f
            p < 0.26f -> (p - 0.18f) / 0.08f * 0.7f
            p < 0.6f -> 0.7f * (1f - (p - 0.26f) / 0.34f)
            else -> 0f
        }
        if (f <= 0f) return
        fill.shader = null
        fill.color = Retro.withAlpha(Color.parseColor("#C9C2FF"), a * 0.16f * f)
        c.drawRect(0f, 0f, width.toFloat(), height * 0.7f, fill)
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
        wash(c, Color.parseColor("#2F5F66"), 0.26f * a)
        centre(2, mid)
        val x = mid[0]; val y = mid[1]
        val far = maxOf(width, height) * 0.75f
        val lv = watchLive.value.coerceIn(0f, 1f)
        soft(c, x, y, 220 * d, Retro.MUSTARD, (0.035f + 0.035f * lv) * a)
        line.shader = null
        line.strokeWidth = 1.4f * d
        for (i in 0 until 5) {
            val q = (ringPhase + i / 5f) % 1f
            val r = 130 * d + q * far
            val fade = (1f - q) * (1f - q)
            line.color = Retro.withAlpha(if (i % 2 == 0) Retro.MUSTARD else Retro.TEAL, a * fade * (0.12f + 0.1f * lv))
            c.drawCircle(x, y, r, line)
        }
        stars(c, t, a * 0.5f, 24, 0.4f)
    }

    private fun embers(c: Canvas, t: Float, a: Float) {
        wash(c, Color.parseColor("#6E3A2A"), 0.3f * a)
        centre(3, mid)
        val hk = timersLive.value.coerceIn(0f, 1f)
        // They rise from the foot of the screen and die out at the dial's top, never over the timers above it,
        // and fade before they reach the dial: only ever behind and around it, never showing through it.
        val from = height * 0.97f
        val to = mid[2] + 10 * d
        val rise = (from - to).coerceAtLeast(40 * d)
        val dialR = (mid[1] - mid[2] - 14 * d).coerceAtLeast(0f)
        for (i in 0 until 40) {
            // The 18 beyond the usual 22 come in (and go) with the timers running.
            val more = if (i < 22) 1f else hk
            if (more <= 0.01f) continue
            val sp = 0.09f + 0.1f * hash(i, 41)
            val q = (emberPhase * sp + hash(i, 42)) % 1f
            val y = from - rise * q
            val x = hash(i, 43) * width + 22 * d * sin(t * (0.4f + 0.6f * hash(i, 44)) + i * 1.3f)
            val off = hypot(x - mid[0], y - mid[1]) - dialR
            val clear = (off / (18 * d)).coerceIn(0f, 1f)
            if (clear <= 0f) continue
            val life = sin(q * PI.toFloat()) * clear * more
            val flick = 0.75f + 0.25f * sin(t * (5f + 4f * hash(i, 45)) + i)
            val tone = Retro.blend(Retro.MUSTARD, Retro.ORANGE, hash(i, 46))
            val r = (1.2f + 1.8f * hash(i, 47)) * d
            dot.color = Retro.withAlpha(tone, a * 0.12f * life * flick)
            c.drawCircle(x, y, r * 3.2f, dot)
            dot.color = Retro.withAlpha(tone, a * 0.7f * life * flick)
            c.drawCircle(x, y, r, dot)
        }
        soft(c, mid[0], mid[1], 200 * d, Retro.ORANGE, (0.03f + 0.03f * hk) * a)
    }

    private val ribbon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonShaders = arrayOfNulls<Shader>(3)
    private var ribbonsFor = 0

    private fun aurora(c: Canvas, t: Float, a: Float) {
        wash(c, Color.parseColor("#163C4A"), 0.36f * a)
        stars(c, t, a * 0.8f, 50, 0.55f)
        val tones = intArrayOf(Color.parseColor("#3FD3A0"), Color.parseColor("#4FB6E0"), Color.parseColor("#9C7BE0"))
        if (ribbonsFor != height) {
            ribbonsFor = height
            for (i in 0 until 3) {
                val y0 = height * (0.08f + 0.07f * i)
                ribbonShaders[i] = LinearGradient(0f, y0 - 40 * d, 0f, y0 + 120 * d,
                    intArrayOf(Color.TRANSPARENT, Retro.withAlpha(tones[i], 0.5f), Color.TRANSPARENT), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            }
        }
        val steps = 28
        for (i in 0 until 3) {
            val y0 = height * (0.08f + 0.07f * i)
            val amp = (20 + 8 * i) * d
            val f = (1.6f + 0.5f * i) * PI.toFloat() / width
            val sp = 0.18f + 0.07f * i
            path.reset()
            for (s in 0..steps) {
                val x = width * s / steps.toFloat()
                val y = y0 + amp * sin(x * f + t * sp + i * 1.9f) + amp * 0.4f * sin(x * f * 2.3f - t * sp * 0.7f)
                if (s == 0) path.moveTo(x, y - 30 * d) else path.lineTo(x, y - 30 * d)
            }
            for (s in steps downTo 0) {
                val x = width * s / steps.toFloat()
                val y = y0 + amp * sin(x * f + t * sp + i * 1.9f) + amp * 0.4f * sin(x * f * 2.3f - t * sp * 0.7f)
                val tall = (70 + 40 * sin(x * f * 0.7f + t * 0.25f + i)) * d
                path.lineTo(x, y + tall)
            }
            path.close()
            ribbon.shader = ribbonShaders[i]
            ribbon.alpha = (255 * a * (0.55f + 0.25f * sin(t * 0.4f + i * 2f))).toInt().coerceIn(0, 255)
            c.drawPath(path, ribbon)
        }
    }

    /** A steady 0..1 for particle [i]'s [salt]th property: the same every frame, so nothing is stored. */
    private fun hash(i: Int, salt: Int): Float {
        var x = i * 374761393 + salt * 668265263
        x = (x xor (x ushr 13)) * 1274126177
        x = x xor (x ushr 16)
        return (x and 0xFFFFFF) / 16777216f
    }
}
