package com.theprobyte.clock

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The ringing screen, the simplest there is: the time, huge; the alarm's name (or which timer is done);
 * Snooze big and low, under the thumb; Stop as a slide, so a pocket or a sleepy tap can't stop it.
 * Comes over the lock screen and turns the screen on. It leaves by itself once nothing is ringing.
 */
class RingActivity : Activity() {
    private lateinit var time: TextView
    private lateinit var what: TextView
    private lateinit var snooze: TextView
    private val listener: () -> Unit = { update() }
    private val minute = object : Runnable {
        override fun run() {
            update()
            val now = System.currentTimeMillis()
            time.postDelayed(this, 60_000L - now % 60_000L + 20L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Retro.BG))
        window.statusBarColor = 0
        window.navigationBarColor = 0
        window.setDecorFitsSystemWindows(false)
        val prefs = ChimeApp.prefs(this)
        Fonts.init(this, prefs.appFont)
        val d = resources.displayMetrics.density

        val root = FrameLayout(this)
        root.setBackgroundColor(Retro.BG)
        val col = Ui.vbox(this)
        col.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(col, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

        // The time and what's ringing, high and quiet; the controls low.
        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 0.9f))
        what = Ui.text(this, "", 20f, Fonts.bodyMedium, Retro.DIM).apply { gravity = Gravity.CENTER; maxLines = 2 }
        time = Ui.text(this, "", 104f, Fonts.display, Retro.INK).apply {
            fontFeatureSettings = "tnum"; gravity = Gravity.CENTER; isSingleLine = true
            includeFontPadding = false
        }
        col.addView(time, Ui.lp())
        col.addView(what, Ui.lp(top = (8 * d).toInt()).apply { leftMargin = (28 * d).toInt(); rightMargin = (28 * d).toInt() })
        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1.2f))

        snooze = TextView(this).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Fonts.bodyMedium
            gravity = Gravity.CENTER
            background = Lens(d, Retro.MUSTARD)
            setTextColor(Retro.INK)
            Ui.pressable(this, 0.95f)
            setOnClickListener { Buzz.buzz(it, Buzz.Kind.CONFIRM); RingService.send(this@RingActivity, RingService.SNOOZE) }
        }
        col.addView(snooze, LinearLayout.LayoutParams(Ui.MATCH, (112 * d).toInt()).apply {
            leftMargin = (22 * d).toInt(); rightMargin = (22 * d).toInt(); bottomMargin = (16 * d).toInt()
        })
        val slide = SlideToStop(this) { RingService.send(this, RingService.STOP) }
        col.addView(slide, LinearLayout.LayoutParams(Ui.MATCH, (72 * d).toInt()).apply {
            leftMargin = (22 * d).toInt(); rightMargin = (22 * d).toInt()
        })
        root.setOnApplyWindowInsetsListener { _, insets ->
            val b = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            col.setPadding(0, b.top, 0, b.bottom + (22 * d).toInt())
            insets
        }
        setContentView(root)
        update()
    }

    override fun onStart() {
        super.onStart()
        Ringing.listen(listener)
        minute.run()
        update()
        spotify()
    }

    private var spotifyAsked = false

    /**
     * A Spotify song ringing: this screen asks Spotify too (Android may not let the ringing service open it),
     * then comes back over it a moment later, so Snooze and Stop stay under the thumb while it plays.
     */
    private fun spotify() {
        val sound = Spotify.ringing ?: return
        if (spotifyAsked) return
        spotifyAsked = true
        time.postDelayed({
            if (Spotify.ringing == null || Spotify.playing(this)) return@postDelayed
            if (Spotify.open(this, sound)) time.postDelayed({
                if (Ringing.current.isNotEmpty()) try {
                    startActivity(android.content.Intent(this, RingActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                } catch (e: Exception) { }
            }, 2500)
        }, 1200)
    }

    override fun onStop() {
        Ringing.unlisten(listener)
        time.removeCallbacks(minute)
        super.onStop()
    }

    private fun update() {
        val cur = Ringing.current.toList()
        if (cur.isEmpty()) { finish(); return }
        time.text = Words.clock(this, System.currentTimeMillis()).let { s -> if (Words.h24(this)) s else s.substringBefore(' ') }
        val a = Ringing.alarm
        val timers = Ringing.timers
        what.text = when {
            a != null && timers.isNotEmpty() -> (a.label.ifEmpty { "Alarm" }) + " · " + Timers.doneWords(timers.map { it.label })
            a != null -> a.label.ifEmpty { "Alarm" }
            else -> Timers.doneWords(timers.map { it.label })
        }
        val mins = a?.let { r -> Store.alarm(this, r.alarmId)?.snooze?.takeIf { it > 0 } } ?: ChimeApp.prefs(this).snooze
        snooze.text = if (a != null) "Snooze · $mins min" else "+1 min"
        snooze.contentDescription = if (a != null) "Snooze for $mins minutes" else "Add 1 minute"
    }

    // Back doesn't stop it (nor leave it ringing behind): the screen stays until Snooze or Stop.
    @Deprecated("Back is held here on purpose")
    override fun onBackPressed() {}

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return true
        return super.onKeyDown(keyCode, event)
    }
}

/**
 * Stop, as a slide: a knob at the left of a glass track; drag it to the right end and let go to stop.
 * Let go short and it springs back. TalkBack can still press it (a slide is hard without sight).
 */
@SuppressLint("ViewConstructor")
class SlideToStop(ctx: Context, private val onStop: () -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val glass = Glass(36 * d, d, null, Glass.Depth.WELL)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bodyMedium }
    private val rf = RectF()
    private val k = Motion.follow(0f)
    private var run: Motion.Runner? = null
    private var dragging = false
    private var grabX = 0f
    private var done = false

    init {
        background = glass
        contentDescription = "Stop. Slide right, or double tap"
        isClickable = true
        isFocusable = true
    }

    private val travel get() = width - height.toFloat()

    // TalkBack's double tap.
    override fun performClick(): Boolean { super.performClick(); finish(); return true }

    private fun finish() {
        if (done) return
        done = true
        Buzz.buzz(this, Buzz.Kind.CONFIRM)
        onStop()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return true
        val pos = k.value * travel
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Only the knob can be taken (the slide starts from it).
                if (e.x > pos + height * 1.3f) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                grabX = e.x - pos
                run?.cancel()
                Buzz.buzz(this, Buzz.Kind.SOFT)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val v = ((e.x - grabX) / travel).coerceIn(0f, 1f)
                k.snap(v)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                if (k.value > 0.86f && e.actionMasked == MotionEvent.ACTION_UP) {
                    k.to(1f)
                    run = Motion.run(this, k, { invalidate() })
                    finish()
                } else {
                    k.to(0f)
                    run = Motion.run(this, k, { invalidate() })
                }
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val v = k.value.coerceIn(0f, 1.05f)
        // "Slide to stop", fading as the knob passes over it.
        words.textSize = 17 * d
        words.color = Retro.withAlpha(Retro.INK, 0.7f * (1f - v * 1.4f).coerceIn(0f, 1f))
        c.drawText("Slide to stop", width / 2f + h / 4f, h / 2f + 6 * d, words)
        // A trail of brick behind the knob.
        rf.set(4 * d, 4 * d, v * travel + h - 4 * d, h - 4 * d)
        knob.color = Retro.withAlpha(Retro.BRICK, 0.22f * v)
        c.drawRoundRect(rf, h / 2f, h / 2f, knob)
        val cx = v * travel + h / 2f
        knob.color = Retro.BRICK
        c.drawCircle(cx, h / 2f, h / 2f - 7 * d, knob)
        ink.color = Retro.INK
        ink.strokeWidth = 2.4f * d
        Glyphs.draw(c, Glyphs.G.STOP, cx, h / 2f, 22 * d, ink)
    }
}
