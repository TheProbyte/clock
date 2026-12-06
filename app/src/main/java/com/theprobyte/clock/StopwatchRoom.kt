package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import kotlin.math.cos
import kotlin.math.sin

/**
 * The stopwatch: a dial of 60 ticks with the seconds lighting round it and the time big in the middle,
 * then its laps, newest first (the fastest teal, the slowest brick, once there are 3). The big button
 * starts and pauses it; Lap and Reset sit just above the dock. It carries on in the background, with a
 * notification (Lap, Pause), and after a restart.
 */
class StopwatchRoom(home: HomeScreen) : Room(home) {
    override val title = "Stopwatch"
    private var face: WatchFace? = null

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

    override val plusGlyph get() = if (watch().running) Glyphs.G.PAUSE else Glyphs.G.PLAY
    override val plusSaid get() = if (watch().running) "Pause" else "Start"

    override fun plus(v: View) {
        val e = SystemClock.elapsedRealtime()
        Store.editStopwatch(ctx) { s -> if (s.running) s.pause(e) else s.start(e) }
    }

    override fun gone() { face = null }

    override fun build(into: LinearLayout) {
        val s = watch()
        val f = WatchFace(ctx)
        face = f
        into.addView(f, Ui.lp(bottom = (12 * d).toInt()))

        val splits = s.splits()
        if (s.laps.isNotEmpty()) {
            val ext = s.extremes()
            val rows = ArrayList<View>()
            for (i in s.laps.indices.reversed()) {
                val r = Ui.hbox(ctx)
                r.gravity = Gravity.CENTER_VERTICAL
                r.minimumHeight = (44 * d).toInt()
                r.addView(Ui.text(ctx, "Lap ${i + 1}", 14f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams((64 * d).toInt(), Ui.WRAP))
                val mark = when (i) { ext?.first -> "fastest"; ext?.second -> "slowest"; else -> "" }
                val color = when (i) { ext?.first -> Retro.TEAL; ext?.second -> Retro.BRICK; else -> Retro.INK }
                r.addView(Ui.text(ctx, mark, 12.5f, Fonts.bodyMedium, color), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
                r.addView(Ui.text(ctx, hundredths(splits[i]), 16f, Fonts.bodyMedium, color).apply { fontFeatureSettings = "tnum" },
                    LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { rightMargin = (18 * d).toInt() })
                r.addView(Ui.text(ctx, hundredths(s.laps[i]), 14f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END },
                    LinearLayout.LayoutParams((86 * d).toInt(), Ui.WRAP))
                r.contentDescription = "Lap ${i + 1}, ${hundredths(splits[i])}" + if (mark.isNotEmpty()) ", $mark" else ""
                rows.add(r)
            }
            into.addView(SettingsUi.group(ctx, rows.take(60)).apply { setPadding((16 * d).toInt(), (2 * d).toInt(), (16 * d).toInt(), (2 * d).toInt()) },
                Ui.lp(bottom = (12 * d).toInt()))
        }

        // Lap while it runs; Reset once it's paused (undone with the pill).
        val row = Ui.hbox(ctx)
        if (s.running) {
            row.addView(Ui.button(ctx, "Lap", glyph = Glyphs.G.FLAG) {
                val e = SystemClock.elapsedRealtime()
                Store.editStopwatch(ctx) { it.lap(e) }
            }, LinearLayout.LayoutParams(0, (52 * d).toInt(), 1f))
        } else if (s.before > 0L) {
            row.addView(Ui.button(ctx, "Reset", glyph = Glyphs.G.RESTORE) {
                val kept = Stopwatch.fromJson(watch().toJson())
                Store.editStopwatch(ctx) { it.reset() }
                host.undo.show("Stopwatch reset") { Store.editStopwatch(ctx) { w -> w.before = kept.before; w.laps.clear(); w.laps.addAll(kept.laps) } }
            }, LinearLayout.LayoutParams(0, (52 * d).toInt(), 1f))
        }
        if (row.childCount > 0) into.addView(row, Ui.lp(bottom = (4 * d).toInt()))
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
 * The stopwatch's dial: 60 ticks, the seconds lighting round them in mustard, a dot running on the ring,
 * the time big in the middle and this lap's time under it. Redrawn every frame while it runs.
 */
@SuppressLint("ViewConstructor")
class WatchFace(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }

    init { contentDescription = "Stopwatch" }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, minOf(width, (320 * d).toInt()))
    }

    override fun onDraw(c: Canvas) {
        val s = Store.stopwatch(context)
        val e = SystemClock.elapsedRealtime()
        val total = s.total(e)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 10 * d
        val sec = (total % 60_000L) / 1000f
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90.0)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val long = i % 5 == 0
            val lit = total > 0 && i <= sec.toInt()
            tick.color = if (lit) Retro.withAlpha(Retro.MUSTARD, if (long) 0.95f else 0.7f) else Retro.withAlpha(Retro.INK, if (long) 0.36f else 0.16f)
            tick.strokeWidth = (if (long) 2.4f else 1.6f) * d
            val r1 = r - (if (long) 16 else 10) * d
            c.drawLine(cx + ca * r1, cy + sa * r1, cx + ca * r, cy + sa * r, tick)
        }
        if (total > 0) {
            val a = Math.toRadians(sec * 6.0 - 90.0)
            dot.color = Retro.MUSTARD
            c.drawCircle(cx + cos(a).toFloat() * (r + 1 * d), cy + sin(a).toFloat() * (r + 1 * d), 5 * d, dot)
        }
        big.typeface = Fonts.display
        big.color = Retro.INK
        val words = StopwatchRoom.hundredths(total)
        big.textSize = (r * 0.36f).coerceAtMost(58 * d)
        // Long times shrink to fit inside the ring.
        while (big.measureText(words) > r * 1.5f && big.textSize > 20 * d) big.textSize -= 2 * d
        c.drawText(words, cx, cy + big.textSize * 0.34f, big)
        small.color = Retro.DIM
        small.textSize = 13 * d
        val lap = if (s.laps.isNotEmpty()) "Lap ${s.laps.size + 1} · " + StopwatchRoom.hundredths(total - s.laps.last()) else if (total == 0L) "Ready" else if (s.running) "" else "Paused"
        if (lap.isNotEmpty()) c.drawText(lap, cx, cy + big.textSize * 0.34f + 26 * d, small)
        if (s.running && isShown) postInvalidateOnAnimation()
    }
}
