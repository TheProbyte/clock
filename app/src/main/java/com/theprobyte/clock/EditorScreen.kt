package com.theprobyte.clock

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import java.time.ZoneId

/**
 * An alarm, new or changed, rising from the bottom over the sky of the hour being set (it turns from
 * night to dawn to day as the dial does): the time dial (the hours' ring the day's colours, its knob the
 * sun or the moon), the days in frosted glass with quick choices under them, its name, and how it rings
 * as four tiles (sound, snooze, gentle rise, vibration).
 * The dock: back (leaves it as it was; the pill offers to save what changed), Delete held for one
 * that's saved, and Save.
 */
@SuppressLint("ViewConstructor")
class EditorScreen(host: MainActivity, private val id: Long?) : Screen(host) {
    private val d = resources.displayMetrics.density
    private val page = Page(context, bottomAlign = true)
    private val was: Alarm? = id?.let { Store.alarm(context, it)?.copy() }
    /** What's being made; saved only by Save. */
    val a: Alarm = was?.copy() ?: Alarm(0L, 7, 0).also { n ->
        // A new one starts at the next round half hour an hour from now, as a morning alarm would.
        val t = java.time.LocalTime.now().plusHours(1)
        n.hour = t.hour; n.minute = if (t.minute < 30) 30 else 0
        if (t.minute >= 30) n.hour = (n.hour + 1) % 24
    }
    private val start = a.copy()
    private val dial: TimeDial
    private val daysRow: DaysRow
    private val daysWords = Ui.text(context, "", 13f, Fonts.body, Retro.DIM)
    private val name = Ui.input(context, "Name it (wake up, pills…)")
    private val soundTile: OptionTile
    private val snoozeTile: OptionTile
    private val save: LensButton
    /** The sky of the hour being set, behind it all (dawn's rose at 6, stars at midnight). */
    private val sky = Scene(context, this)
    private val snoozes = listOf(0, 5, 10, 15, 20, 30)

    override val way get() = Way.RISE

    // Any touch wakes a sky that had come to rest.
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) sky.nudge()
        return super.dispatchTouchEvent(e)
    }

    init {
        addView(sky, LayoutParams(Ui.MATCH, Ui.MATCH))
        sky.hourIs(a.hour + a.minute / 60f)
        sky.start(0)
        val c = page.content
        c.setPadding((14 * d).toInt(), (20 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        c.addView(Ui.title(context, if (was == null) "New alarm" else "Alarm", 28f), Ui.lp(bottom = (2 * d).toInt()))
        dial = TimeDial(context, a.hour, a.minute) { h, m -> a.hour = h; a.minute = m; sky.hourIs(h + m / 60f); told() }
        c.addView(dial, Ui.lp(bottom = (12 * d).toInt()))

        // The days, in frosted glass: tap or slide across them, or a quick choice under them.
        val days = Ui.vbox(context)
        days.background = Glass(24 * d, d)
        days.setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (12 * d).toInt())
        daysRow = DaysRow(context, a.days) { all -> a.days = all; told() }
        days.addView(daysRow, Ui.lp())
        daysWords.gravity = Gravity.CENTER
        days.addView(daysWords, Ui.lp(top = (2 * d).toInt(), bottom = (8 * d).toInt()))
        val quick = Ui.hbox(context)
        quick.gravity = Gravity.CENTER_HORIZONTAL
        val choices = listOf("Once" to 0, "Weekdays" to 0b0011111, "Weekends" to 0b1100000, "Every day" to 0b1111111)
        for ((i, pair) in choices.withIndex()) {
            val (word, bits) = pair
            val chip = Ui.text(context, word, 13f, Fonts.bodyMedium, Retro.INK).apply {
                gravity = Gravity.CENTER
                background = Lens(d)
                setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
                isSingleLine = true
            }
            Ui.pressable(chip)
            chip.setOnClickListener { Buzz.buzz(it, Buzz.Kind.SOFT); a.days = bits; daysRow.show(bits); told() }
            quick.addView(chip, LinearLayout.LayoutParams(Ui.WRAP, (34 * d).toInt()).apply { if (i > 0) leftMargin = (6 * d).toInt() })
        }
        days.addView(quick, Ui.lp())
        c.addView(days, Ui.lp(bottom = (10 * d).toInt()))

        name.setText(a.name)
        name.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        name.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        name.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, b: Int, cn: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, cn: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { a.name = s?.toString()?.trim().orEmpty() }
        })
        c.addView(Ui.pill(context, null, name), Ui.lp(bottom = (10 * d).toInt()))

        // How it rings, as four frosted tiles: tap one to change it.
        val prefs = ChimeApp.prefs(context)
        soundTile = OptionTile(context, Glyphs.G.MUSIC, "Sound", Retro.MUSTARD)
        soundTile.value = Sounds.nameOf(a.sound, a.soundName)
        soundTile.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); pickSound(it) }
        snoozeTile = OptionTile(context, Glyphs.G.SNOOZE, "Snooze", Retro.TEAL)
        snoozeTile.value = snoozeWords()
        snoozeTile.setOnClickListener {
            // Each tap the next length; hold for them all.
            Buzz.buzz(it, Buzz.Kind.TICK)
            a.snooze = snoozes[(snoozes.indexOf(a.snooze).coerceAtLeast(0) + 1) % snoozes.size]
            snoozeTile.retell(snoozeWords())
        }
        Hold.attach(snoozeTile) { _, _ -> snoozeMenu() }
        val gentle = OptionTile(context, Glyphs.G.SUN, "Gentle rise", Retro.ORANGE)
        fun gentleWords() = if (!a.gentle) "Starts at full" else if (prefs.rise <= 0) "Off in Settings" else "Full after ${prefs.rise} s"
        gentle.on = a.gentle
        gentle.value = gentleWords()
        gentle.setOnClickListener { Buzz.buzz(it, Buzz.Kind.SOFT); a.gentle = !a.gentle; gentle.on = a.gentle; gentle.retell(gentleWords()) }
        val buzz = OptionTile(context, Glyphs.G.VIBRATE, "Vibration", Retro.AVOCADO)
        fun buzzWords() = if (a.vibrate) "With the sound" else "Sound only"
        buzz.on = a.vibrate
        buzz.value = buzzWords()
        buzz.setOnClickListener { Buzz.buzz(it, Buzz.Kind.SOFT); a.vibrate = !a.vibrate; buzz.on = a.vibrate; buzz.retell(buzzWords()) }
        for (pair in listOf(soundTile to snoozeTile, gentle to buzz)) {
            val r = Ui.hbox(context)
            r.addView(pair.first, LinearLayout.LayoutParams(0, (80 * d).toInt(), 1f))
            r.addView(pair.second, LinearLayout.LayoutParams(0, (80 * d).toInt(), 1f).apply { leftMargin = (10 * d).toInt() })
            c.addView(r, Ui.lp(bottom = (10 * d).toInt()))
        }

        val bar = Ui.hbox(context)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(RoundButton(context, Glyphs.G.BACK) { leave() }.apply { contentDescription = "Back" })
        if (was != null) {
            // A tap deletes it (the pill brings it back).
            bar.addView(RoundButton(context, Glyphs.G.TRASH) { Buzz.buzz(it, Buzz.Kind.CONFIRM); delete() }.apply { contentDescription = "Delete"; tint = Retro.BRICK },
                LinearLayout.LayoutParams((52 * d).toInt(), (52 * d).toInt()).apply { leftMargin = (10 * d).toInt() })
        }
        save = Ui.button(context, "Save", filled = true) { Buzz.buzz(it, Buzz.Kind.CONFIRM); keep() }
        save.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
        bar.addView(save, LinearLayout.LayoutParams(0, (56 * d).toInt(), 1f).apply { leftMargin = (10 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))
        // The dial gives way, once, so the days, the name and the four tiles fit above the dock without scrolling.
        viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                viewTreeObserver.removeOnPreDrawListener(this)
                val room = page.scroll.height - page.scroll.paddingTop - page.scroll.paddingBottom
                val over = c.height - room
                if (room <= 0 || over <= 0) return true
                dial.most = (dial.height - over).coerceAtLeast((240 * d).toInt())
                dial.requestLayout()
                return false
            }
        })
        told()
    }

    private fun snoozeWords(): String {
        val s = ChimeApp.prefs(context).snooze
        return if (a.snooze == 0) "$s min, as Settings" else "${a.snooze} min"
    }

    private fun snoozeMenu(): Held {
        val rows = snoozes.map { m ->
            MenuPop.Row(if (m == 0) "As Settings (${ChimeApp.prefs(context).snooze} min)" else "$m min", if (m == a.snooze) Glyphs.G.CHECK else Glyphs.G.SNOOZE) {
                a.snooze = m
                snoozeTile.retell(snoozeWords())
            }
        }
        return MenuPop(context, snoozeTile, rows, host::note, beside = true).also { it.open(this) }
    }

    /** Arriving, the parts come up in turn under the dial. */
    override fun onShown() {
        super.onShown()
        if (entered) return
        entered = true
        val c = page.content
        Motion.enter((1 until c.childCount).map { c.getChildAt(it) }, step = 50L)
    }

    private var entered = false

    /** The words that follow a change: the days in words, and when it would ring under the time. */
    private fun told() {
        daysWords.text = if (a.days == 0) "Once, the next time it's ${Words.hm(a.hour, a.minute, Words.h24(context))}" else Days.words(a.days, Words.weekStart(context))
        val probe = a.copy().apply { on = true; skip = 0L; snoozedTo = 0L }
        val now = System.currentTimeMillis()
        val at = Next.ring(probe, now, ZoneId.systemDefault())
        dial.under = at?.let { "in " + Words.until(it - now) } ?: ""
    }

    private fun changed(): Boolean = was == null || a.toJson().toString() != start.toJson().toString()

    /** Save: kept and booked; the pill says when it rings. */
    private fun keep() {
        host.hideKeyboard()
        val now = System.currentTimeMillis()
        val keepA = a.copy().apply { on = true; snoozedTo = 0L
            // A changed time or days lets go of a skip meant for the old one.
            if (was == null || was.hour != hour || was.minute != minute || was.days != days) skip = 0L
        }
        if (keepA.id == 0L) keepA.id = Store.newId(context)
        Store.put(context, keepA, if (was == null) "new" else "changed")
        host.pop()
        val at = Next.ring(keepA, now, ZoneId.systemDefault())
        host.note(at?.let { "Rings in " + Words.until(it - now) } ?: "Saved")
    }

    private fun delete() {
        val id = id ?: return
        val gone = Store.remove(context, id) ?: return
        host.pop()
        host.undo.show("Alarm deleted") { Store.put(context, gone, "undo delete") }
    }

    /** Back leaves it as it was; what changed can still be saved from the pill. */
    private fun leave() {
        host.hideKeyboard()
        val keepA = a.copy()
        val changed = changed() && was != null
        host.pop()
        if (changed) host.undo.show("Left as it was", "Save") {
            Store.put(context, keepA.apply { on = true; snoozedTo = 0L }, "changed")
        }
    }

    override fun onBack(): Boolean { leave(); return true }

    /** The sound: the phone's alarm sound, Chime's own, a Spotify song, or one picked from the phone's sounds. */
    /** Screenshots: the sound menu, open. */
    fun demoSounds() = pickSound(soundTile)

    private fun pickSound(anchor: View) = SoundPick.open(host, this, anchor, a.sound, forTimers = false) { sound, name -> setSound(sound, name) }

    private fun setSound(sound: String, name: String) {
        a.sound = sound
        a.soundName = name
        soundTile.retell(Sounds.nameOf(sound, name))
    }
}

/**
 * One of the editor's frosted tiles: a glyph, what it is, and how it's set; a switch-like one ([on]) glows
 * in its colour while on. The words change by fading out and back in ([retell]).
 */
@SuppressLint("ViewConstructor")
class OptionTile(ctx: android.content.Context, private val glyph: Glyphs.G, private val title: String, private val accent: Int) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val glass = Glass(22 * d, d)
    private val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val words = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val lit = Motion.pop(0f)
    private val fade = Motion.text(1f)
    private val clock = Motion.Clock()
    private var shown = ""
    private var next: String? = null
    /** Null: not a switch (it always shows its colour a little). */
    var on: Boolean? = null
        set(v) {
            field = v
            val goal = if (v == false) 0f else 1f
            if (!isAttachedToWindow || !Motion.on) lit.snap(goal) else lit.to(goal)
            glass.glow = if (v == false) null else Retro.withAlpha(accent, 0.6f)
            glass.glowX = 30 * d; glass.glowY = 26 * d
            go()
        }
    var value: String
        get() = next ?: shown
        set(v) { shown = v; next = null; fade.snap(1f); said(); invalidate() }

    init {
        background = glass
        isClickable = true
        Ui.pressable(this, 0.97f)
        lit.snap(1f)
        glass.glow = Retro.withAlpha(accent, 0.45f)
        glass.glowX = 30 * d; glass.glowY = 26 * d
    }

    /** New words: the old fade out, the new fade in. */
    fun retell(v: String) {
        if (v == value) return
        if (!Motion.on || !isAttachedToWindow) { value = v; return }
        next = v
        fade.to(0f)
        go()
    }

    private fun said() { contentDescription = "$title, $value" }

    private fun go() { clock.rest(); postInvalidateOnAnimation() }

    override fun onDraw(c: android.graphics.Canvas) {
        val dt = clock.dt(); val now = clock.nowMs
        var moving = lit.step(dt, now)
        if (fade.step(dt, now)) moving = true
        val n = next
        if (n != null && fade.value <= 0.02f) { shown = n; next = null; fade.to(1f); said(); moving = true }
        if (moving) postInvalidateOnAnimation()
        val k = lit.value.coerceIn(0f, 1.2f)
        val pad = 14 * d
        ink.style = android.graphics.Paint.Style.STROKE
        ink.strokeWidth = 1.8f * d
        ink.strokeCap = android.graphics.Paint.Cap.ROUND
        ink.color = Retro.blend(Retro.withAlpha(Retro.INK, 0.45f), accent, k.coerceAtMost(1f))
        Glyphs.draw(c, glyph, pad + 11 * d, pad + 11 * d, 20 * d, ink)
        if (on != null) {
            // A small light in the corner: lit while on.
            ink.style = android.graphics.Paint.Style.FILL
            ink.color = Retro.withAlpha(Retro.INK, 0.12f)
            c.drawCircle(width - pad - 5 * d, pad + 8 * d, 5 * d, ink)
            ink.color = Retro.withAlpha(accent, k.coerceIn(0f, 1f))
            c.drawCircle(width - pad - 5 * d, pad + 8 * d, 5 * d * (0.5f + 0.5f * k), ink)
        }
        words.typeface = Fonts.bodyMedium
        words.textSize = 15 * d
        words.color = Retro.INK
        c.drawText(title, pad, height - pad - 20 * d, words)
        words.typeface = Fonts.body
        words.textSize = 12.5f * d
        words.color = Retro.withAlpha(Retro.DIM, fade.value.coerceIn(0f, 1f))
        c.drawText(fit(shown, width - 2 * pad), pad, height - pad - 2 * d, words)
    }

    private fun fit(s: String, w: Float): String {
        if (words.measureText(s) <= w || s.length < 2) return s
        var n = s.length
        while (n > 1 && words.measureText(s, 0, n) + words.measureText("…") > w) n--
        return s.substring(0, n) + "…"
    }
}
