package com.theprobyte.clock

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The things a sky is drawn from: a wash of light from the top, soft glows, the sun and its rays, the moon,
 * stars, drifting clouds, rain, snow, fog, a storm's flash, rings going out, rising embers and the northern
 * lights. No rooms in it: each piece takes the canvas, the time [t] in seconds and how much it shows [a], and
 * a screen's sky ([Scene]) is a few of them together. It keeps its own paints, paths and gradients, and
 * everything that moves is worked out from the time, so nothing is made as it draws. One per sky; tell it
 * the size it draws on ([size]) before drawing.
 */
class Sky(private val d: Float) {
    private var w = 0
    private var h = 0

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val moonLit = Path()
    private val moonBite = Path()
    private var moonAt = Float.NaN
    private val clouds = arrayOfNulls<Path>(3)
    private val ray = Path()

    /** The room it draws on: clouds and rays are shaped for it once, and gradients made for the old size are let go. */
    fun size(width: Int, height: Int) {
        if (width == w && height == h) return
        w = width; h = height
        // Three clouds, each a few round puffs as one shape.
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
        java.util.Arrays.fill(topFor, 0)
        sunFor = 0
        ribbonsFor = 0
    }

    // ---------------------------------------------------------------- light

    // A few washes kept (two skies crossing, each between two colours), so none is made again each frame.
    private val topFor = IntArray(4)
    private val top = Array(4) { Paint() }
    private var topNext = 0

    /** A wash of [color] from the top, gone by just over half the way down. */
    fun wash(c: Canvas, color: Int, a: Float) {
        if (a <= 0.002f) return
        var i = -1
        for (j in topFor.indices) if (topFor[j] == color) { i = j; break }
        if (i < 0) {
            i = topNext; topNext = (topNext + 1) % topFor.size
            topFor[i] = color
            top[i].shader = LinearGradient(0f, 0f, 0f, h * 0.62f, color, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        top[i].alpha = (255 * a).toInt()
        c.drawRect(0f, 0f, w.toFloat(), h * 0.62f, top[i])
    }

    /**
     * A wash [f] of the way from [from] to [to]: the two kept washes laid over each other in the mix's
     * proportions, so a colour that changes all the time (a dial being turned) never makes a new gradient.
     */
    fun wash(c: Canvas, from: Int, to: Int, f: Float, a: Float) {
        if (f <= 0.001f || from == to) { wash(c, from, a); return }
        if (f >= 0.999f) { wash(c, to, a); return }
        wash(c, from, a * (1f - f) / (1f - a * f))
        wash(c, to, a * f)
    }

    /** The light of the hour [hr] (0 to 24) from the top: night's blue, dawn's rose, a clear day, dusk. */
    fun hourWash(c: Canvas, hr: Float, a: Float) {
        when {
            hr < 4.5f -> wash(c, NIGHT, a)
            hr < 6.5f -> wash(c, NIGHT, DAWN, (hr - 4.5f) / 2f, a)
            hr < 9f -> wash(c, DAWN, NOON, (hr - 6.5f) / 2.5f, a)
            hr < 16.5f -> wash(c, NOON, a)
            hr < 19f -> wash(c, NOON, DUSK, (hr - 16.5f) / 2.5f, a)
            hr < 21.5f -> wash(c, DUSK, NIGHT, (hr - 19f) / 2.5f, a)
            else -> wash(c, NIGHT, a)
        }
    }

    /** How dark the hour [hr] is: 1 at night (stars), 0 by day (clouds), easing between round dawn and dusk. */
    fun dark(hr: Float): Float = when { hr < 5f || hr > 21f -> 1f; hr < 7f -> (7f - hr) / 2f; hr > 19f -> (hr - 19f) / 2f; else -> 0f }

    // A glow's gradient per colour, made once and placed each time (kept side by side: no boxed numbers).
    private val softGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val softFor = IntArray(12)
    private val softShaders = arrayOfNulls<RadialGradient>(12)
    private var softNext = 0
    private val softAt = android.graphics.Matrix()

    /** A glow fading smoothly out from [x], [y] to nothing at [r]. */
    fun soft(c: Canvas, x: Float, y: Float, r: Float, color: Int, a: Float) {
        if (a <= 0.003f || r <= 0f) return
        val solid = color or 0xFF000000.toInt()
        var i = -1
        for (j in softFor.indices) if (softFor[j] == solid && softShaders[j] != null) { i = j; break }
        if (i < 0) {
            i = softNext; softNext = (softNext + 1) % softFor.size
            softFor[i] = solid
            softShaders[i] = RadialGradient(0f, 0f, 1f, intArrayOf(solid, Retro.withAlpha(solid, 0.45f), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        val sh = softShaders[i] ?: return
        softAt.setScale(r, r)
        softAt.postTranslate(x, y)
        sh.setLocalMatrix(softAt)
        softGlow.shader = sh
        softGlow.alpha = (255 * (a * 1.3f).coerceIn(0f, 1f)).toInt()
        c.drawCircle(x, y, r, softGlow)
    }

    /** A glow [f] of the way from one colour to another: the two kept glows in the mix's proportions (as [wash]). */
    fun soft(c: Canvas, x: Float, y: Float, r: Float, from: Int, to: Int, f: Float, a: Float) {
        if (f <= 0.001f) { soft(c, x, y, r, from, a); return }
        if (f >= 0.999f) { soft(c, x, y, r, to, a); return }
        val whole = (a * 1.3f).coerceIn(0f, 0.95f)
        soft(c, x, y, r, from, whole * (1f - f) / (1f - whole * f) / 1.3f)
        soft(c, x, y, r, to, a * f)
    }

    // ---------------------------------------------------------------- sun, moon, stars

    private val sunGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sunFor = 0

    /** The sun top right in [color]: a wide glow, the disc, and with [rays] slow rays turning round it, each breathing. */
    fun sun(c: Canvas, t: Float, a: Float, color: Int = SUN, rays: Boolean = true) {
        val x = w * 0.84f
        val y = h * 0.07f
        val r = w * 0.62f
        if (sunFor != color) {
            sunFor = color
            sunGlow.shader = RadialGradient(0f, 0f, r, Retro.withAlpha(color, 0.42f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        c.save()
        c.translate(x, y)
        sunGlow.alpha = (255 * a).toInt()
        c.drawCircle(0f, 0f, r, sunGlow)
        if (rays) {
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

    /** A small sun at [x], [y], as low ([warm] 0, orange) or high (1, gold) as it is. */
    fun smallSun(c: Canvas, x: Float, y: Float, warm: Float, a: Float) {
        soft(c, x, y, 70 * d, LOW_SUN, HIGH_SUN, warm, 0.16f * a)
        dot.color = Retro.withAlpha(Retro.blend(Retro.blend(LOW_SUN, HIGH_SUN, warm), Color.WHITE, 0.3f), 0.9f * a)
        c.drawCircle(x, y, 11 * d, dot)
    }

    /** [n] stars twinkling over the top [reach] of the height, fainter lower down. */
    fun stars(c: Canvas, t: Float, a: Float, n: Int, reach: Float) {
        if (a <= 0.004f) return
        for (i in 0 until n) {
            val x = hash(i, 1) * w
            val y = hash(i, 2) * h * reach
            val tw = 0.5f + 0.5f * sin(t * (0.6f + 1.8f * hash(i, 3)) + hash(i, 4) * 6.28f)
            val far = 1f - y / (h * reach) * 0.6f
            dot.color = Retro.withAlpha(Retro.INK, a * far * (0.18f + 0.62f * tw))
            c.drawCircle(x, y, (0.7f + 1.1f * hash(i, 5)) * d, dot)
        }
    }

    /** The moon top right. */
    fun moon(c: Canvas, a: Float) = moon(c, a, w * 0.8f, h * 0.1f)

    /** The moon at [x], [y], [k] of its usual size: a lit crescent, its dark side only just there. */
    fun moon(c: Canvas, a: Float, x: Float, y: Float, k: Float = 1f) {
        val r = 17 * d * k
        soft(c, x, y, 90 * d * k, MOON_GLOW, 0.1f * a)
        // The dark side only just there (as earthshine), so the sky shows through it: never a hole.
        dot.color = Retro.withAlpha(MOON, 0.06f * a)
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
        dot.color = Retro.withAlpha(MOON, 0.9f * a)
        c.drawPath(moonLit, dot)
    }

    // ---------------------------------------------------------------- weather

    /** [n] clouds in [tone] drifting across the top [reach] of the height. */
    fun drift(c: Canvas, t: Float, a: Float, n: Int, tone: Int, strength: Float, reach: Float) {
        if (a <= 0.004f) return
        for (i in 0 until n) {
            val shape = clouds[i % 3] ?: continue
            val sp = (6f + 10f * hash(i, 11)) * d
            val span = w + 220 * d
            val x = ((t * sp + hash(i, 12) * span) % span) - 160 * d
            val y = h * (0.04f + reach * hash(i, 13)) + 6 * d * sin(t * 0.3f + i)
            fill.shader = null
            fill.color = Retro.withAlpha(tone, a * strength * (0.6f + 0.4f * hash(i, 14)))
            c.save()
            c.translate(x, y)
            c.drawPath(shape, fill)
            c.restore()
        }
    }

    /** [n] streaks of rain, slanting, fading as they fall. */
    fun rain(c: Canvas, t: Float, a: Float, n: Int, speed: Float) {
        line.shader = null
        line.strokeWidth = 1.3f * d
        val fall = h * 0.75f
        for (i in 0 until n) {
            val sp = (0.55f + 0.5f * hash(i, 21)) * speed
            val q = (t * sp + hash(i, 22)) % 1f
            val y = q * fall
            val x = hash(i, 23) * (w + 60 * d) - y * 0.18f
            val len = (12 + 12 * hash(i, 24)) * d
            line.color = Retro.withAlpha(RAIN, a * 0.32f * (1f - q * 0.8f))
            c.drawLine(x, y, x - len * 0.18f, y + len, line)
        }
    }

    /** Snow coming slowly down, swaying. */
    fun snow(c: Canvas, t: Float, a: Float) {
        val fall = h * 0.8f
        for (i in 0 until 56) {
            val sp = 0.05f + 0.07f * hash(i, 31)
            val q = (t * sp + hash(i, 32)) % 1f
            val y = q * fall
            val x = hash(i, 33) * w + 16 * d * sin(t * (0.5f + hash(i, 34)) + i)
            dot.color = Retro.withAlpha(Color.WHITE, a * 0.6f * (1f - q * 0.7f))
            c.drawCircle(x, y, (1.3f + 2f * hash(i, 35)) * d, dot)
        }
    }

    /** Long banks of fog sliding past each other. */
    fun fog(c: Canvas, t: Float, a: Float) {
        fill.shader = null
        for (i in 0 until 5) {
            val y = h * (0.06f + 0.11f * i)
            val x = w * 0.5f + w * 0.35f * sin(t * (0.05f + 0.03f * i) + i * 2f)
            fill.color = Retro.withAlpha(Retro.INK, a * 0.04f)
            c.save()
            c.scale(4f, 1f, x, y)
            c.drawCircle(x, y, 26 * d, fill)
            c.drawCircle(x, y, 16 * d, fill)
            c.restore()
        }
    }

    /** A storm's lightning: two quick flickers, then dark till the next. */
    fun flash(c: Canvas, t: Float, a: Float) {
        val period = 6.5f
        val p = t % period
        val f = when {
            p < 0.08f -> p / 0.08f
            p < 0.18f -> 1f - (p - 0.08f) / 0.1f
            p < 0.26f -> (p - 0.18f) / 0.08f * 0.7f
            p < 0.6f -> 0.7f * (1f - (p - 0.26f) / 0.34f)
            else -> 0f
        }
        if (f <= 0f) return
        fill.shader = null
        fill.color = Retro.withAlpha(FLASH, a * 0.16f * f)
        c.drawRect(0f, 0f, w.toFloat(), h * 0.7f, fill)
    }

    // ---------------------------------------------------------------- rings, embers, ribbons

    /** Five rings going out from [x], [y], [phase] of the way (carried on by whoever draws), brighter the more [lively]. */
    fun rings(c: Canvas, x: Float, y: Float, phase: Float, lively: Float, a: Float) {
        val far = maxOf(w, h) * 0.75f
        line.shader = null
        line.strokeWidth = 1.4f * d
        for (i in 0 until 5) {
            val q = (phase + i / 5f) % 1f
            val r = 130 * d + q * far
            val fade = (1f - q) * (1f - q)
            line.color = Retro.withAlpha(if (i % 2 == 0) Retro.MUSTARD else Retro.TEAL, a * fade * (0.12f + 0.1f * lively))
            c.drawCircle(x, y, r, line)
        }
    }

    /**
     * Embers rising from the foot of the screen to [upTo], more of them the more [lively] (0 to 1), fading
     * before they reach the round thing at [x], [y] ([clearR] across from its middle): only ever behind and
     * around it, never showing through it.
     */
    fun embers(c: Canvas, t: Float, phase: Float, lively: Float, x: Float, y: Float, clearR: Float, upTo: Float, a: Float) {
        val from = h * 0.97f
        val rise = (from - upTo).coerceAtLeast(40 * d)
        for (i in 0 until 40) {
            // The 18 beyond the usual 22 come in (and go) with [lively].
            val more = if (i < 22) 1f else lively
            if (more <= 0.01f) continue
            val sp = 0.09f + 0.1f * hash(i, 41)
            val q = (phase * sp + hash(i, 42)) % 1f
            val ey = from - rise * q
            val ex = hash(i, 43) * w + 22 * d * sin(t * (0.4f + 0.6f * hash(i, 44)) + i * 1.3f)
            val off = hypot(ex - x, ey - y) - clearR
            val clear = (off / (18 * d)).coerceIn(0f, 1f)
            if (clear <= 0f) continue
            val life = sin(q * PI.toFloat()) * clear * more
            val flick = 0.75f + 0.25f * sin(t * (5f + 4f * hash(i, 45)) + i)
            val tone = Retro.blend(Retro.MUSTARD, Retro.ORANGE, hash(i, 46))
            val r = (1.2f + 1.8f * hash(i, 47)) * d
            dot.color = Retro.withAlpha(tone, a * 0.12f * life * flick)
            c.drawCircle(ex, ey, r * 3.2f, dot)
            dot.color = Retro.withAlpha(tone, a * 0.7f * life * flick)
            c.drawCircle(ex, ey, r, dot)
        }
    }

    private val ribbon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonShaders = arrayOfNulls<Shader>(3)
    private var ribbonsFor = 0

    /** The northern lights: three ribbons of green, blue and violet waving across the top. */
    fun ribbons(c: Canvas, t: Float, a: Float) {
        if (ribbonsFor != h) {
            ribbonsFor = h
            for (i in 0 until 3) {
                val y0 = h * (0.08f + 0.07f * i)
                ribbonShaders[i] = LinearGradient(0f, y0 - 40 * d, 0f, y0 + 120 * d,
                    intArrayOf(Color.TRANSPARENT, Retro.withAlpha(LIGHTS[i], 0.5f), Color.TRANSPARENT), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            }
        }
        val steps = 28
        for (i in 0 until 3) {
            val y0 = h * (0.08f + 0.07f * i)
            val amp = (20 + 8 * i) * d
            val f = (1.6f + 0.5f * i) * PI.toFloat() / w
            val sp = 0.18f + 0.07f * i
            path.reset()
            for (s in 0..steps) {
                val x = w * s / steps.toFloat()
                val y = y0 + amp * sin(x * f + t * sp + i * 1.9f) + amp * 0.4f * sin(x * f * 2.3f - t * sp * 0.7f)
                if (s == 0) path.moveTo(x, y - 30 * d) else path.lineTo(x, y - 30 * d)
            }
            for (s in steps downTo 0) {
                val x = w * s / steps.toFloat()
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
    fun hash(i: Int, salt: Int): Float {
        var x = i * 374761393 + salt * 668265263
        x = (x xor (x ushr 13)) * 1274126177
        x = x xor (x ushr 16)
        return (x and 0xFFFFFF) / 16777216f
    }

    /** The sky's own colours (the rest are the palette's), each read once. */
    companion object {
        val NIGHT = Color.parseColor("#2A2F6E")
        val DAWN = Color.parseColor("#D9725C")
        val NOON = Color.parseColor("#3C8DB5")
        val DUSK = Color.parseColor("#B4558A")
        val SUN = Color.parseColor("#F2B54A")
        val LOW_SUN = Color.parseColor("#F08A4B")
        val HIGH_SUN = Color.parseColor("#F6C453")
        val MOON = Color.parseColor("#F4EBD8")
        val MOON_GLOW = Color.parseColor("#9FB4E8")
        val RAIN = Color.parseColor("#A9C8E8")
        val FLASH = Color.parseColor("#C9C2FF")
        val CLEAR_DAY = Color.parseColor("#E8A33D")
        val CLEAR_NIGHT = Color.parseColor("#2C3277")
        val PARTLY_DAY = Color.parseColor("#D9A048")
        val PARTLY_NIGHT = Color.parseColor("#2E3566")
        val CLOUD = Color.parseColor("#5C6A7C")
        val FOG = Color.parseColor("#77706A")
        val WET = Color.parseColor("#36668C")
        val SNOW = Color.parseColor("#9DB7D2")
        val STORM = Color.parseColor("#4A3B78")
        val DEEP_TEAL = Color.parseColor("#2F5F66")
        val EMBER = Color.parseColor("#6E3A2A")
        val POLAR = Color.parseColor("#163C4A")
        private val LIGHTS = intArrayOf(Color.parseColor("#3FD3A0"), Color.parseColor("#4FB6E0"), Color.parseColor("#9C7BE0"))
    }
}
