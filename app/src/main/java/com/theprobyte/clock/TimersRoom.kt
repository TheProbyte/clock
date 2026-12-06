package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Timers: as many at once as you like, each a card (a ring draining round the time left, its name, when
 * it ends; play or pause, +1 min, reset); one that's done glows brick with Stop. Under them, nearest the
 * thumb, "Start one": 6 lengths as tiles, 3 across, smallest first (the ones you used, then usual ones;
 * a tap starts it, hold to take it away), and under them "Your own length", which opens the keypad.
 * Hold a card: rename, reset, held Delete (with undo).
 */
class TimersRoom(home: HomeScreen) : Room(home) {
    override val title = "Timers"
    private val faces = ArrayList<TimerFace>()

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

    override fun create(v: View) {
        TimerSheet.open(host, home) { sec, label -> Timers.start(ctx, sec, label) }
    }

    override fun build(into: LinearLayout) {
        faces.clear()
        val timers = Store.timers(ctx)
        // Done ones first, then running by when they end, then paused.
        val el = SystemClock.elapsedRealtime()
        val order = timers.sortedWith(compareBy<Timer>({ if (it.ringing) 0 else if (it.running) 1 else 2 }, { it.remaining(el) }))
        for (t in order) into.addView(card(t), Ui.lp(bottom = (10 * d).toInt()))

        into.addView(Ui.label(ctx, "Start one").apply { setPadding((4 * d).toInt(), 0, 0, 0) }, Ui.lp(top = ((if (timers.isEmpty()) 4 else 8) * d).toInt(), bottom = (8 * d).toInt()))
        for (row in lengths().chunked(3)) {
            val line = Ui.hbox(ctx)
            for ((i, sec) in row.withIndex()) {
                val tile = LengthTile(ctx, sec)
                tile.setOnClickListener {
                    Buzz.buzz(it, Buzz.Kind.CONFIRM)
                    Timers.start(ctx, sec)
                }
                Hold.attach(tile) { _, _ -> tileMenu(tile, sec) }
                line.addView(tile, LinearLayout.LayoutParams(0, (78 * d).toInt(), 1f).apply { if (i > 0) leftMargin = (10 * d).toInt() })
            }
            for (k in row.size until 3) line.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = (10 * d).toInt() })
            into.addView(line, Ui.lp(bottom = (10 * d).toInt()))
        }
        into.addView(AddTile(ctx, "Your own length") { create(it) }.apply { across = true }, Ui.lp(bottom = (4 * d).toInt()))
    }

    /** 6 lengths: the ones you used (newest 6), filled up with usual ones; smallest first. */
    private fun lengths(): List<Int> {
        val used = ChimeApp.prefs(ctx).presets
        val usual = listOf(60, 180, 300, 600, 900, 1500, 1800, 3600)
        return (used + usual.filter { it !in used }).take(6).sorted()
    }

    private fun tileMenu(anchor: View, sec: Int): Held {
        val prefs = ChimeApp.prefs(ctx)
        val rows = listOf(MenuPop.Row("Take away", Glyphs.G.CLOSE, Retro.BRICK) {
            val before = prefs.presets
            prefs.presets = before.filter { it != sec }
            // A usual one taken away is kept out by putting the next usual one ahead of it.
            if (sec !in before) prefs.presets = (lengths().filter { it != sec }).take(6)
            home.refresh()
            host.undo.show(Words.length(sec) + " taken away") { prefs.presets = before; home.refresh() }
        })
        return MenuPop(ctx, anchor, rows, host::note, beside = true).also { it.open(home) }
    }

    private fun card(t: Timer): View {
        val c = Ui.vbox(ctx)
        c.background = Glass(24 * d, d, null, if (t.ringing) Glass.Depth.FLOAT else Glass.Depth.PANEL).apply {
            if (t.ringing) { glow = Retro.BRICK; glowX = 50 * d; glowY = 50 * d }
        }
        c.setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        val face = TimerFace(ctx, t.id)
        faces.add(face)
        c.addView(face, Ui.lp())
        val row = Ui.hbox(ctx)
        row.gravity = Gravity.CENTER_VERTICAL
        if (t.ringing) {
            row.addView(Ui.button(ctx, "Stop", filled = true, accent = Retro.BRICK) { Timers.reset(ctx, t.id) }, LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f))
        } else {
            val play = RoundButton(ctx, if (t.running) Glyphs.G.PAUSE else Glyphs.G.PLAY, filled = !t.running) { Timers.toggle(ctx, t.id) }
            play.size = 48
            play.contentDescription = if (t.running) "Pause" else "Start"
            row.addView(play)
            if (!t.running && t.left != t.total) {
                row.addView(GlyphTap(ctx, Glyphs.G.RESTORE) { Timers.reset(ctx, t.id) }.apply { contentDescription = "Reset" },
                    LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { leftMargin = (8 * d).toInt() })
            }
            row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        }
        row.addView(Ui.button(ctx, "+1 min") { Timers.addMinute(ctx, t.id) }, LinearLayout.LayoutParams(Ui.WRAP, (48 * d).toInt()).apply { leftMargin = (10 * d).toInt() })
        c.addView(row, Ui.lp(top = (10 * d).toInt()))
        c.contentDescription = (t.label.ifEmpty { "Timer" }) + ", " + Words.length((t.total / 1000).toInt())
        Hold.attach(c) { _, _ -> menu(c, t) }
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
 * A timer's face: a ring draining round as its time goes (brick in the last 10 seconds and once done),
 * the time left big beside it, its name and when it ends. Drawn again each second while it runs.
 */
@SuppressLint("ViewConstructor")
class TimerFace(ctx: Context, private val id: Long) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.body; fontFeatureSettings = "tnum" }
    private val rf = RectF()

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (88 * d).toInt())

    override fun onDraw(c: Canvas) {
        val t = Store.timer(context, id) ?: return
        val el = SystemClock.elapsedRealtime()
        val left = t.remaining(el).coerceAtLeast(0L)
        val k = if (t.total > 0) (left.toFloat() / t.total).coerceIn(0f, 1f) else 0f
        val r = height / 2f - 6 * d
        val cx = r + 4 * d
        val cy = height / 2f
        ring.strokeWidth = 6 * d
        ring.color = Retro.withAlpha(Retro.INK, 0.08f)
        c.drawCircle(cx, cy, r, ring)
        val urgent = t.ringing || (t.running && left < 10_000L)
        ring.color = if (urgent) Retro.BRICK else if (t.running) Retro.MUSTARD else Retro.withAlpha(Retro.MUSTARD, 0.55f)
        rf.set(cx - r, cy - r, cx + r, cy + r)
        if (t.ringing) c.drawCircle(cx, cy, r, ring) else c.drawArc(rf, -90f, -360f * k, false, ring)
        val x = cx + r + 18 * d
        big.typeface = Fonts.display
        big.textSize = 38 * d
        big.color = if (t.ringing) Retro.BRICK else Retro.INK
        val words = if (t.ringing) "Done" else Words.span(left)
        c.drawText(words, x, cy + 12 * d, big)
        small.textSize = 13.5f * d
        small.color = Retro.INK
        val name = t.label.ifEmpty { Words.length((t.total / 1000).toInt()) + " timer" }
        c.drawText(name, x, cy - 30 * d, small)
        small.color = Retro.DIM
        val under = when {
            t.ringing -> "Rang at " + Words.clock(context, System.currentTimeMillis() - (el - t.endsAt).coerceAtLeast(0L))
            t.running -> "Ends at " + Words.clock(context, System.currentTimeMillis() + left)
            left == t.total -> Words.length((t.total / 1000).toInt()) + ", ready"
            else -> "Paused"
        }
        c.drawText(under, x, cy + 34 * d, small)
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

/** A length to start with a tap: the number big, what it counts under it ("5" over "min"). */
@SuppressLint("ViewConstructor")
class LengthTile(ctx: Context, sec: Int) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum"; typeface = Fonts.display }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium }
    private val number: String
    private val unit: String

    init {
        val h = sec / 3600; val m = (sec / 60) % 60; val s = sec % 60
        when {
            sec < 60 -> { number = "$s"; unit = "sec" }
            sec < 3600 && s == 0 -> { number = "$m"; unit = "min" }
            sec < 3600 -> { number = "$m:${s.toString().padStart(2, '0')}"; unit = "min" }
            m == 0 && s == 0 -> { number = "$h"; unit = if (h == 1) "hour" else "hours" }
            else -> { number = "$h:${m.toString().padStart(2, '0')}"; unit = "hours" }
        }
        background = Glass(20 * d, d)
        contentDescription = "Start a " + Words.length(sec) + " timer"
        isClickable = true
        Ui.pressable(this, 0.94f)
    }

    override fun onDraw(c: Canvas) {
        big.textSize = 28 * d
        big.color = Retro.INK
        c.drawText(number, width / 2f, height / 2f + 4 * d, big)
        small.textSize = 12 * d
        small.color = Retro.DIM
        c.drawText(unit, width / 2f, height / 2f + 24 * d, small)
    }
}
