package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * One of home's four rooms (alarms, timers, stopwatch, world clock): it fills the page's words, and what's
 * new in it is made from inside it (an empty room's mark, a dashed tile beside what's there).
 */
abstract class Room(val home: HomeScreen) {
    val ctx: Context get() = home.context
    val host: MainActivity get() = home.host
    val d: Float get() = home.resources.displayMetrics.density
    /** The words at the top (the room's title) and the quiet line on its right. */
    abstract val title: String
    open fun aside(): String = ""
    /** Fills [into] (low on the page, nearest the thumb last). */
    abstract fun build(into: LinearLayout)
    /** Makes something new here (a new alarm, the keypad, a city). */
    open fun create(v: View) {}
    /** Something changed: true if the room moved itself on in place (no rebuilding, so nothing jumps). */
    open fun update(): Boolean = false
    /** Every second while the room is showing (only rooms with something counting need it). */
    open fun second() {}
    open val ticks: Boolean get() = false
    /** The room's main thing (the stopwatch's face, the timer dial): the sky behind centres on it. */
    open fun focus(): View? = null
    /** True while [build] runs for the room arriving (the app opening, or a swipe to it): its things may draw themselves in. */
    var opening = false
    /** Called when the room goes (its views are let go). */
    open fun gone() {}
    /** Pulled up past the bottom and let go: asks again, then [done] (true if it worked). False: it can't. */
    open fun pull(done: (Boolean) -> Unit): Boolean = false
    open val pulls: Boolean get() = false

    /** An empty room: its mark, lit, is the button that makes the first one. */
    fun ask(into: LinearLayout, glyph: Glyphs.G, title: String, sub: String) {
        val mark = EmptyMark(ctx).apply { this.glyph = glyph; asks = true; contentDescription = title }
        mark.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); create(it) }
        into.addView(mark, LinearLayout.LayoutParams((120 * d).toInt(), (104 * d).toInt()).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = (12 * d).toInt() })
        into.addView(Ui.text(ctx, title, 17f, Fonts.bodyMedium, Retro.INK).apply { gravity = Gravity.CENTER }, Ui.lp(top = (6 * d).toInt()))
        into.addView(Ui.text(ctx, sub, 14f, Fonts.body, Retro.DIM).apply { gravity = Gravity.CENTER }, Ui.lp(top = (2 * d).toInt(), bottom = (10 * d).toInt()))
        mark.breathe()
    }
}

/**
 * Home, low as Notes' board: the room's title at the top to read, then what's in it nearest the thumb.
 * Swipe left or right to go between the rooms (the words follow the finger); the dock: Settings, and the
 * four rooms in one glass track (the tint slides to the one you're in). Nothing here scrolls unless it
 * has to (a long list of alarms).
 */
@SuppressLint("ViewConstructor")
class HomeScreen(host: MainActivity) : Screen(host) {
    private companion object {
        /** Rooms already seen since Chime started (they draw themselves in only that first time), and the dock risen. */
        val seen = BooleanArray(5)
        var docked = false
    }
    private val d = resources.displayMetrics.density
    val page = Page(context, bottomAlign = true)
    private val head = Ui.hbox(context)
    private val titleView = Ui.title(context, "", 30f)
    private val aside = Ui.text(context, "", 13f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum" }
    val body = Ui.vbox(context)
    private val rooms = PillRow(context)
    private var room: Room
    private var built = false
    /** The moving sky behind it all, one per room. */
    private val scene = Scene(context, this) { focusView(it) }
    /** The next room, built beside this one while a swipe brings it in (under the page, so the dock stays on top). */
    /**
     * Which room is showing (0 alarms, 1 weather, 2 stopwatch, 3 timers, 4 world clock). Kept apart from the
     * dock's pill, which moves on the moment a swipe is let go, while the page is still on its way.
     */
    private var shown = 0
    val current: Int get() = shown
    private val peekFrame = PeekFrame(context)
    /** Under the page: the sun that rises from behind the dock as the weather is pulled up. */
    private val pullSun = PullSun(context)
    private var peek: Room? = null
    private var peekAt = -1
    private var peekCol: LinearLayout? = null
    private var peekBody: LinearLayout? = null
    private var peekTitle: TextView? = null
    private var peekAside: TextView? = null

    private val listener: () -> Unit = { if (isAttachedToWindow) { scene.nudge(); refresh() } }

    // Any touch wakes a sky that had come to rest.
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) scene.nudge()
        return super.dispatchTouchEvent(e)
    }

    init {
        head.gravity = Gravity.BOTTOM
        head.setPadding((4 * d).toInt(), (28 * d).toInt(), (4 * d).toInt(), (14 * d).toInt())
        titleView.isSingleLine = true
        titleView.ellipsize = TextUtils.TruncateAt.END
        head.addView(titleView, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        head.addView(aside, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { bottomMargin = (6 * d).toInt() })
        page.content.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), (10 * d).toInt())
        page.content.addView(head, Ui.lp())
        page.content.addView(body, Ui.lp())
        // Everything's in reach already: no pulling down to rest lower, and a page that fits stays still.
        page.scroll.restAt = { 0f }
        page.scroll.stretchy = false

        val bar = Ui.hbox(context)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(RoundButton(context, Glyphs.G.GEAR) { host.push(SettingsScreen(host)) }.apply { contentDescription = "Settings"; size = 56 })
        val glyphs = listOf(Glyphs.G.BELL, Glyphs.G.SUN, Glyphs.G.STOPWATCH, Glyphs.G.TIMER, Glyphs.G.GLOBE)
        val names = listOf("Alarms", "Weather", "Stopwatch", "Timers", "World clock")
        rooms.background = Lens(d)
        val pad = (4 * d).toInt()
        rooms.setPadding(pad, pad, pad, pad)
        for ((i, g) in glyphs.withIndex()) {
            val t = GlyphPill(context, g)
            rooms.pill(t)
            // One track of glass for all four: only the tint is glass inside it.
            t.background = null
            t.contentDescription = names[i]
            Ui.pressable(t)
            t.setOnClickListener {
                if (rooms.chosen == i) return@setOnClickListener
                Buzz.buzz(it, Buzz.Kind.SOFT)
                slideTo(i, 0f)
            }
            rooms.addView(t, LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f))
        }
        bar.addView(rooms, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = (12 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(scene, LayoutParams(Ui.MATCH, Ui.MATCH))
        addView(peekFrame, LayoutParams(Ui.MATCH, Ui.MATCH))
        addView(pullSun, LayoutParams(Ui.MATCH, Ui.MATCH))
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))

        val start = ChimeApp.prefs(context).room.coerceIn(0, 4)
        shown = start
        room = make(start)
        rooms.choose(start, animate = false)
        scene.start(start)
    }

    /** Room [i]'s main thing (the one showing, or the one coming in), for the sky behind it. */
    fun focusView(i: Int): View? = if (i == peekAt) peek?.focus() else if (i == current) room.focus() else null

    private fun make(i: Int): Room = when (i) {
        1 -> WeatherRoom(this)
        2 -> StopwatchRoom(this)
        3 -> TimersRoom(this)
        4 -> WorldRoom(this)
        else -> AlarmsRoom(this)
    }


    /** Goes to room [i] at once (from outside: a notification, a shortcut); [animate]: its words come in. */
    fun go(i: Int, animate: Boolean = true) {
        if (i == shown && built) return
        slideRun?.cancel()
        landing = -1
        unlift()
        dropPeek()
        page.content.translationX = 0f
        page.content.alpha = 1f
        swap(i)
        rooms.choose(i, animate)
        build(animate)
    }

    private fun swap(i: Int) {
        room.gone()
        shown = i
        ChimeApp.prefs(context).room = i
        room = make(i)
        scene.to(i)
    }

    fun <T : Room> roomAs(): T? {
        @Suppress("UNCHECKED_CAST")
        return room as? T
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Store.listen(listener)
        Ringing.listen(listener)
        tick.run()
    }

    override fun onDetachedFromWindow() {
        Store.unlisten(listener)
        Ringing.unlisten(listener)
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onShown() {
        scene.go()
        // The first time since Chime started, the dock rises in under the thumb as the room's things come in above it.
        if (!built && !docked && Motion.on) {
            val dock = page.dock
            val s = Motion.gentle(1f)
            s.to(0f, 120L, System.nanoTime() / 1_000_000)
            dock.translationY = 46 * d
            dock.alpha = 0f
            Motion.run(dock, s, { v -> dock.translationY = 46 * d * v; dock.alpha = (1f - v).coerceIn(0f, 1f) }, { dock.translationY = 0f; dock.alpha = 1f })
        }
        build(!built)
        built = true
        docked = true
    }

    /** Something changed (an alarm saved, a timer done): moved on in place where the room can, else built again. */
    fun refresh() {
        aside.text = room.aside()
        if (!room.update()) build(false)
    }

    private fun build(animate: Boolean, arriving: Boolean = animate) {
        // A room draws itself in only the first time it's seen since Chime started; after that it's simply there.
        val first = !seen[shown]
        seen[shown] = true
        titleView.text = room.title
        aside.text = room.aside()
        body.removeAllViews()
        room.opening = arriving && first
        room.build(body)
        room.opening = false
        if (animate && first) Motion.enter((0 until body.childCount).map { body.getChildAt(it) }, step = 46L)
    }

    // ---------------------------------------------------------------- swiping between rooms

    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var swiping = false
    private var mayswipe = false
    private var drag = 0f
    private var vt: android.view.VelocityTracker? = null
    private var slideRun: Motion.Runner? = null
    /** The room a slide is landing on (-1: none), so a finger catching it carries on from there. */
    private var landing = -1
    /** Pulling the page up (the weather: let go past the line to ask again). */
    private var lifting = false
    private var startY = 0f
    private var armed = false
    private var liftRun: Motion.Runner? = null

    private fun began(e: MotionEvent) {
        downX = e.x; downY = e.y
        swiping = false
        lifting = false
        // Not from the dock (its pills are tapped), nor while a sheet or menu is over the page.
        mayswipe = e.y < page.dock.top + page.dock.paddingTop && getChildAt(childCount - 1) === page
        vt?.recycle()
        vt = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
    }

    private fun startsSwipe(e: MotionEvent): Boolean {
        if (!mayswipe || swiping || lifting) return swiping || lifting
        val dx = e.x - downX
        val dy = e.y - downY
        // Up, in a room that asks again when pulled, with nothing more to scroll to: the page lifts.
        if (room.pulls && !pullSun.busy && slideRun == null && dy < -slop * 1.5f && abs(dy) > abs(dx) * 1.5f &&
            !page.scroll.canScrollVertically(1)) {
            lifting = true
            armed = false
            liftRun?.cancel(); liftRun = null
            startY = e.y + page.content.translationY / LIFT_GIVE
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        if (!pullSun.busy && abs(dx) > slop * 1.5f && abs(dx) > abs(dy) * 1.5f) {
            swiping = true
            startX = e.x
            slideRun?.cancel()
            slideRun = null
            drag = page.content.translationX
            // Caught while landing: it has landed (the room you see is the room you're on), and the finger
            // carries on from where that room sits, so the next swipe is from it, never from the one before.
            if (landing >= 0) {
                val w = width.toFloat()
                val at = drag + if (landing > shown) w else -w
                land(landing)
                drag = at
                put(at)
            }
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return swiping
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> began(e)
            MotionEvent.ACTION_MOVE -> { vt?.addMovement(e); if (startsSwipe(e)) return true }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { began(e); return true }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (!startsSwipe(e)) return true
                if (lifting) { lift(startY - e.y); return true }
                var dx = e.x - startX + drag
                // No room that way: it gives a little, as an end does.
                if ((current == 0 && dx > 0f) || (current == 4 && dx < 0f)) dx *= 0.28f
                val w = width.toFloat().coerceAtLeast(1f)
                put(dx.coerceIn(-w, w))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (lifting) { lifting = false; letGo(); vt?.recycle(); vt = null; return true }
                if (swiping) {
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val v = if (e.actionMasked == MotionEvent.ACTION_UP) vt?.xVelocity ?: 0f else 0f
                    val dx = page.content.translationX
                    val far = width * 0.33f
                    val fast = 600 * d
                    val to = when {
                        (dx < -far || v < -fast) && v <= fast && current < 4 -> current + 1
                        (dx > far || v > fast) && v >= -fast && current > 0 -> current - 1
                        else -> current
                    }
                    if (to == current) settleBack(v) else { Buzz.buzz(this, Buzz.Kind.SOFT); finish(to, v) }
                }
                swiping = false
                vt?.recycle(); vt = null
            }
        }
        return true
    }

    /**
     * The pages where the finger has them: this room moved [dx], and the room it's going toward right beside
     * it (built the moment it's needed), coming in as this one goes, the sky behind turning with them.
     */
    private fun put(dx: Float) {
        val w = width.toFloat().coerceAtLeast(1f)
        page.content.translationX = dx
        val toward = if (dx < 0f) current + 1 else if (dx > 0f) current - 1 else -1
        if (toward in 0..4) {
            if (peekAt != toward) makePeek(toward)
            peekCol?.translationX = dx + if (dx < 0f) w else -w
        } else if (peekAt >= 0 && abs(dx) < 1f) {
            peekCol?.translationX = if (peekAt > current) w else -w
        }
        val f = (abs(dx) / w).coerceIn(0f, 1f)
        page.content.alpha = 1f - 0.5f * f
        peekCol?.alpha = 0.5f + 0.5f * f
        scene.blend(if (peekAt >= 0 && toward == peekAt) peekAt else -1, f)
    }

    // ---------------------------------------------------------------- pulling up to ask again

    /** The finger [dist] above where it started: the page follows it with less and less give. */
    private fun lift(dist: Float) {
        val most = 170 * d
        val l = if (dist <= 0f) 0f else most * (1f - kotlin.math.exp(-dist * LIFT_GIVE / most))
        setLift(l)
        val now = l >= PullSun.LINE * d
        if (now != armed) { armed = now; if (now) Buzz.buzz(this, Buzz.Kind.TICK) }
    }

    private fun setLift(l: Float) {
        page.content.translationY = -l
        pullSun.dockTop = page.dock.top.toFloat()
        pullSun.lift = l
    }

    /** Let go: past the line it asks again, the page resting a little up while the sun turns; else it all sinks back. */
    private fun letGo() {
        val from = -page.content.translationY
        if (armed && room.pull { ok -> asked(ok) }) {
            Buzz.buzz(this, Buzz.Kind.SOFT)
            pullSun.spin()
            glideLift(from, PullSun.HOLD * d)
        } else glideLift(from, 0f)
        armed = false
    }

    private fun glideLift(from: Float, to: Float, done: () -> Unit = {}) {
        liftRun?.cancel()
        val s = Motion.gentle(from)
        s.to(to)
        liftRun = Motion.run(this, s, { setLift(it.coerceAtLeast(0f)) }, { liftRun = null; setLift(to); done() })
    }

    /**
     * The answer came: the sun slows and sinks with the page as it fades, all at once and on one spring, and
     * what the room says changes in place, the new fading in over the old (nothing taken away and built in).
     */
    private fun asked(ok: Boolean) {
        if (!isAttachedToWindow) return
        pullSun.finish(ok)
        if (!ok) Weather.trouble?.let { host.note(it) }
        glideLift(-page.content.translationY, 0f)
        if (ok && room.pulls) { aside.text = room.aside(); rebuildSoftly() }
    }

    /** The weather's sun is up asking (or sinking with the answer). */
    val asking get() = pullSun.busy

    /** The room built again where it is, the new crossfading over the old (which goes on drawing in the overlay). */
    private fun rebuildSoftly() {
        if (!Motion.on) { build(false); return }
        val old = (0 until body.childCount).map { body.getChildAt(it) }
        for (v in old) body.overlay.add(v)
        room.opening = false
        room.build(body)
        val fresh = (0 until body.childCount).map { body.getChildAt(it) }
        for (v in fresh) v.alpha = 0f
        val s = Motion.gentle(0f)
        s.to(1f)
        Motion.run(body, s, { k ->
            val a = k.coerceIn(0f, 1f)
            for (v in fresh) v.alpha = a
            for (v in old) v.alpha = 1f - a
        }, {
            for (v in fresh) v.alpha = 1f
            for (v in old) body.overlay.remove(v)
        })
    }

    /**
     * Asking again with no pull (Pane's weather opening Chime here): the page lifts a little with the sun rising
     * under it, as if pulled, and the answer comes in the same way. Not again within 2 minutes of the last answer.
     */
    fun askAgain() {
        if (room !is WeatherRoom || lifting || liftRun != null || pullSun.busy || !isLaidOut) return
        if (!room.pulls) return
        if (System.currentTimeMillis() - ChimeApp.prefs(context).weatherAt < 2 * 60_000L && Weather.demo == null) return
        pullSun.dockTop = page.dock.top.toFloat()
        if (!room.pull { ok -> asked(ok) }) return
        Buzz.buzz(this, Buzz.Kind.SOFT)
        pullSun.spin()
        glideLift(0f, PullSun.HOLD * d)
    }

    /** Leaving the room: nothing stays lifted, the sun goes. */
    private fun unlift() {
        liftRun?.cancel(); liftRun = null
        lifting = false; armed = false
        page.content.translationY = 0f
        pullSun.stop()
    }

    /** Screenshots: the weather held pulled up past the line, its sun lit. */
    fun demoPull() { pullSun.dockTop = page.dock.top.toFloat(); setLift(PullSun.LINE * d * 1.05f) }

    /** Screenshots: held mid-swipe, [f] of the way to the next room. */
    fun demoSwipe(f: Float) = put(-width * f)

    /** Screenshots: a swipe to the next room let go [f] of the way, landing as a finger's would. */
    fun demoLetGo(f: Float) { put(-width * f); finish(current + 1, 0f) }

    /** Builds room [i] beside the page, laid out as the page's own words are, so it lands exactly where it'll stay. */
    private fun makePeek(i: Int) {
        dropPeek()
        val col = Ui.vbox(context)
        col.setPadding(page.content.paddingLeft, page.content.paddingTop, page.content.paddingRight, page.content.paddingBottom)
        val h = Ui.hbox(context)
        h.gravity = Gravity.BOTTOM
        h.setPadding(head.paddingLeft, head.paddingTop, head.paddingRight, head.paddingBottom)
        val t = Ui.title(context, "", 30f).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val a = Ui.text(context, "", 13f, Fonts.body, Retro.DIM).apply { fontFeatureSettings = "tnum" }
        h.addView(t, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        h.addView(a, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { bottomMargin = (6 * d).toInt() })
        col.addView(h, Ui.lp())
        val b = Ui.vbox(context)
        col.addView(b, Ui.lp())
        val r = make(i)
        t.text = r.title
        a.text = r.aside()
        r.opening = !seen[i]
        r.build(b)
        r.opening = false
        peek = r; peekAt = i; peekCol = col; peekBody = b; peekTitle = t; peekAside = a
        peekFrame.gap = page.height - page.scroll.bottom + page.scroll.paddingBottom
        peekFrame.addView(col)
    }

    private fun dropPeek() {
        peek?.gone()
        peek = null; peekAt = -1
        peekFrame.removeAllViews()
        peekCol = null; peekBody = null; peekTitle = null; peekAside = null
    }

    /** Let go short of halfway (and not flicked): both glide back, and the room that came in is let go. */
    private fun settleBack(v: Float = 0f) {
        slideRun?.cancel()
        landing = -1
        // A slide caught by the finger and brought back: the pill comes back too.
        if (rooms.chosen != shown) rooms.choose(shown, true)
        val s = Motion.sheet(page.content.translationX)
        s.snap(page.content.translationX, v)
        s.to(0f)
        slideRun = Motion.run(this, s, { put(it) }, {
            slideRun = null
            put(0f)
            dropPeek()
            scene.blend(-1, 0f)
        })
    }

    /** On to room [i]: the pages carry on the way they were going (at the finger's speed), then it's the room. */
    private fun finish(i: Int, v: Float) {
        slideRun?.cancel()
        if (peekAt != i) makePeek(i)
        rooms.choose(i, true)
        val w = width.toFloat().coerceAtLeast(1f)
        val goal = if (i > current) -w else w
        val s = Motion.sheet(page.content.translationX)
        s.snap(page.content.translationX, v)
        s.to(goal)
        landing = i
        slideRun = Motion.run(this, s, { x -> put(if (goal < 0) x.coerceIn(goal, 0f) else x.coerceIn(0f, goal)) }, { slideRun = null; land(i) })
    }

    /** The room that came in becomes the page's own: its views move in as they are, nothing built again. */
    private fun land(i: Int) {
        landing = -1
        unlift()
        val r = peek ?: return go(i)
        val b = peekBody ?: return go(i)
        room.gone()
        ChimeApp.prefs(context).room = i
        shown = i
        seen[i] = true
        room = r
        titleView.text = peekTitle?.text
        aside.text = peekAside?.text
        val kids = (0 until b.childCount).map { b.getChildAt(it) }
        b.removeAllViews()
        body.removeAllViews()
        for (k in kids) body.addView(k)
        peek = null
        dropPeek()
        page.content.translationX = 0f
        page.content.alpha = 1f
        scene.commit(i)
    }

    /** To room [i] (a dock pill, Back): the two pages slide across as a swipe would carry them. */
    fun slideTo(i: Int, from: Float) {
        if (i == current) { settleBack(); return }
        val slid = page.content.translationX
        slideRun?.cancel()
        if (abs(i - current) == 1) { makePeek(i); finish(i, 0f); return }
        // Further than the next room: it's built beside this one all the same, and slides in.
        makePeek(i)
        rooms.choose(i, true)
        val w = width.toFloat().coerceAtLeast(1f)
        val goal = if (i > current) -w else w
        // Caught mid-slide, it goes on from where the page is.
        val s = Motion.sheet(if (slid != 0f) slid else from)
        s.to(goal)
        landing = i
        slideRun = Motion.run(this, s, { x ->
            val dx = if (goal < 0) x.coerceIn(goal, 0f) else x.coerceIn(0f, goal)
            page.content.translationX = dx
            peekCol?.translationX = dx + if (goal < 0) w else -w
            val f = (abs(dx) / w).coerceIn(0f, 1f)
            page.content.alpha = 1f - 0.5f * f
            peekCol?.alpha = 0.5f + 0.5f * f
            scene.blend(i, f)
        }, { slideRun = null; land(i) })
    }

    /** Once a second (on the second), what counts is moved on; each minute, the words. */
    private var lastMinute = -1L
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val minute = now / 60_000L
            if (built && lastMinute != -1L && minute != lastMinute) { aside.text = room.aside(); room.second(); if (!room.ticks) refreshMinute() }
            else if (room.ticks) room.second()
            lastMinute = minute
            postDelayed(this, 1000L - now % 1000L + 5L)
        }
    }

    /** A new minute: the alarms' "in 7 h 20 min" and the band move on. */
    private fun refreshMinute() {
        if (room is AlarmsRoom || room is WorldRoom) refresh()
    }

    override fun onBack(): Boolean {
        if (shown != 0) { slideTo(0, 0f); return true }
        return false
    }
}

/** A pill in the dock's room switch: a line drawing in the words' colour (so the tint lights it as it slides). */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class GlyphPill(ctx: Context, private val g: Glyphs.G) : TextView(ctx) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        text = ""
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        post { if (contentDescription == null) contentDescription = Glyphs.said(g) }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        ink.color = currentTextColor
        ink.strokeWidth = 2f * d
        Glyphs.draw(c, g, width / 2f, height / 2f, 22 * d, ink)
    }
}

/**
 * The alarms: the next 24 hours as a band (night shaded, now on the left, each alarm a pin, timers as
 * dots, "sleep for 7 h 20 min if you go now"), then the alarms as cards two across, the next one first.
 * Tap a card to change it; hold it for Skip next, On or off and Delete (held, with undo).
 */
class AlarmsRoom(home: HomeScreen) : Room(home) {
    override val title = "Next 24 hours"
    override fun aside() = "now " + Words.clock(ctx, System.currentTimeMillis())
    override fun create(v: View) = host.push(EditorScreen(host, null))

    /** A card as shown, so turning an alarm on or off changes its words in place (no card moves or jumps). */
    private class Shown(val key: String, val glass: Glass, val box: View, val time: TextView, val name: TextView, val state: TextView, val dot: OnDot)
    private val shown = ArrayList<Shown>()
    private var sleepView: TextView? = null
    private var countView: TextView? = null

    private fun key(a: Alarm) = "${a.id}:${a.hour}:${a.minute}:${a.name}:${a.days}"

    override fun gone() { shown.clear(); sleepView = null; countView = null; band = null; first = null }

    /**
     * On or off, skipped or snoozed: the cards stay where they are and only their words and light change
     * (fading); anything else (a new, changed or deleted alarm) builds the room again.
     */
    override fun update(): Boolean {
        val alarms = Store.alarms(ctx)
        if (shown.isEmpty() || alarms.size != shown.size || alarms.map { key(it) }.toSet() != shown.map { it.key }.toSet()) return false
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        band?.set(alarms, Store.timers(ctx), now, zone)
        sleepView?.let { retell(it, sleepWords(alarms, now, zone)) }
        countView?.let { retell(it, countWords(alarms)) }
        val next = Next.soonest(alarms, now, zone)?.first?.id
        for (v in shown) {
            val a = alarms.first { key(it) == v.key }
            v.dot.set(a.on)
            v.glass.glow = if (a.id == next) Retro.MUSTARD else null
            v.box.invalidate()
            fade(v.time, if (a.on) Retro.INK else Retro.FAINT)
            fade(v.name, if (a.on) Retro.INK else Retro.DIM)
            val (line, skipping) = stateLine(a, now)
            retell(v.state, line, if (skipping) Retro.MUSTARD else Retro.DIM)
            v.box.contentDescription = describe(a, line)
        }
        return true
    }

    /** Words changing in place: out, changed, back in. */
    private fun retell(t: TextView, words: String, color: Int = t.currentTextColor) {
        if (t.text.toString() == words && t.currentTextColor == color) return
        if (!Motion.on) { t.text = words; t.setTextColor(color); return }
        t.animate().setStartDelay(0).alpha(0f).setDuration(120L).withEndAction {
            t.text = words; t.setTextColor(color)
            t.animate().setStartDelay(0).alpha(1f).setDuration(220L).start()
        }.start()
    }

    /** A colour gliding to another. */
    private fun fade(t: TextView, to: Int) {
        val from = t.currentTextColor
        if (from == to) return
        if (!Motion.on) { t.setTextColor(to); return }
        val s = Motion.gentle(0f)
        s.to(1f)
        Motion.run(t, s, { k -> t.setTextColor(Retro.blend(from, to, k.coerceIn(0f, 1f))) }, { t.setTextColor(to) })
    }

    private fun countWords(alarms: List<Alarm>): String {
        val on = alarms.count { it.on }
        return "Alarms · " + (if (on == 0) "all off" else "$on on")
    }

    override fun build(into: LinearLayout) {
        first = null
        shown.clear()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val alarms = Store.alarms(ctx)
        val band = Band(ctx)
        band.set(alarms, Store.timers(ctx), now, zone)
        if (opening) band.reveal()
        Hold.attach(band, tap = true) { _, _ -> dayMenu(band) }
        this.band = band
        into.addView(band, Ui.lp(bottom = (6 * d).toInt()))
        val sleep = Ui.text(ctx, sleepWords(alarms, now, zone), 13.5f, Fonts.body, Retro.DIM).apply {
            fontFeatureSettings = "tnum"
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        }
        sleepView = sleep
        into.addView(sleep, Ui.lp(bottom = (18 * d).toInt()))

        if (!Sure.allGood(ctx)) {
            into.addView(SettingsUi.card(ctx, Ui.text(ctx, "Allow", 22f, Fonts.display, Retro.INK).apply { setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt()) },
                "Alarms may not show on the screen", "Android needs to allow it: tap to see what", Retro.BRICK) {
                host.push(SettingsPageScreen(host, SettingsPage.SURE, null))
            }, Ui.lp(bottom = (14 * d).toInt()))
        }

        if (alarms.isEmpty()) {
            ask(into, Glyphs.G.BELL, "No alarms yet", "Tap the bell to set one")
            return
        }
        val count = Ui.label(ctx, countWords(alarms)).apply { setPadding((4 * d).toInt(), 0, 0, 0) }
        countView = count
        into.addView(count, Ui.lp(bottom = (8 * d).toInt()))
        // The next to ring first, then the rest by when they ring; those off last, by time. A new one's tile last.
        val order = alarms.sortedWith(compareBy<Alarm>({ Next.ring(it, now, zone) == null }, { Next.ring(it, now, zone) ?: 0L }, { it.hour * 60 + it.minute }))
        val tiles: List<Alarm?> = order + listOf(null)
        for (pair in tiles.chunked(2)) {
            val line = Ui.hbox(ctx)
            line.gravity = Gravity.TOP
            for ((k, a) in pair.withIndex()) {
                val v = if (a != null) card(a, now) else AddTile(ctx, "New alarm") { create(it) }
                // Two in a row share a height; one alone keeps its own (stretched to nothing it would vanish).
                line.addView(v, LinearLayout.LayoutParams(0, if (pair.size == 2) Ui.MATCH else Ui.WRAP, 1f).apply { if (k == 0) rightMargin = (10 * d).toInt() })
            }
            if (pair.size == 1) line.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            into.addView(line, Ui.lp(bottom = (10 * d).toInt()))
        }
    }

    /** "Sleep for 7 h 20 min if you go now", or when the next one is, or that nothing rings for a day. */
    private fun sleepWords(alarms: List<Alarm>, now: Long, zone: ZoneId): String {
        val next = Next.soonest(alarms, now, zone) ?: return "No alarms are on"
        val left = next.second - now
        if (left > 24 * 3600_000L) return "Nothing rings in the next 24 hours. Next: " + Words.day(next.second, now, zone) + ", " + Words.clock(ctx, next.second)
        val hour = Instant.ofEpochMilli(now).atZone(zone).hour
        val ringHour = Instant.ofEpochMilli(next.second).atZone(zone).hour
        // In the evening, before a morning alarm, it's said as sleep.
        return if ((hour >= 19 || hour < 4) && ringHour in 3..11) "Sleep for ${Words.until(left)} if you go now"
        else "Next rings in " + Words.until(left)
    }

    private fun card(a: Alarm, now: Long): View {
        val h24 = Words.h24(ctx)
        val c = Ui.vbox(ctx)
        val next = Next.soonest(Store.alarms(ctx), now, ZoneId.systemDefault())
        val isNext = next?.first?.id == a.id
        val glass = Glass(22 * d, d, null, if (isNext) Glass.Depth.FLOAT else Glass.Depth.PANEL).apply {
            glowX = 30 * d; glowY = 30 * d
            if (isNext) glow = Retro.MUSTARD
        }
        c.background = glass
        c.setPadding((16 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
        val top = Ui.hbox(ctx)
        top.gravity = Gravity.BOTTOM
        val time = Ui.text(ctx, Words.hm(a.hour, a.minute, h24, suffix = false), 34f, Fonts.display, if (a.on) Retro.INK else Retro.FAINT).apply {
            fontFeatureSettings = "tnum"
            isSingleLine = true
        }
        top.addView(time)
        if (!h24) top.addView(Ui.text(ctx, Words.ampm(a.hour), 12f, Fonts.bodyMedium, Retro.DIM), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply {
            leftMargin = (4 * d).toInt(); bottomMargin = (8 * d).toInt()
        })
        top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val dot = OnDot(ctx, a.on) { on -> Alarms.turn(ctx, a.id, on); if (on) said(a) }
        top.addView(dot, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()))
        c.addView(top)
        // Its name (or its days), then for a named one its days, then when it rings: each one line, always
        // there, so turning it on or off changes words, never the card's height.
        val days = if (a.repeats) Days.words(a.days, Words.weekStart(ctx)) else "Once"
        val nameView = Ui.text(ctx, a.name.ifEmpty { if (a.repeats) days else "Alarm" }, 14f, Fonts.bodyMedium, if (a.on) Retro.INK else Retro.DIM).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }
        c.addView(nameView, Ui.lp(top = (2 * d).toInt()))
        if (a.name.isNotEmpty()) c.addView(Ui.text(ctx, days, 12.5f, Fonts.body, Retro.DIM).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
        }, Ui.lp(top = (1 * d).toInt()))
        val (line, skipping) = stateLine(a, now)
        val stateView = Ui.text(ctx, line, 12.5f, Fonts.body, if (skipping) Retro.MUSTARD else Retro.DIM).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; fontFeatureSettings = "tnum"
        }
        c.addView(stateView, Ui.lp(top = (1 * d).toInt()))
        c.contentDescription = describe(a, line)
        c.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); host.push(EditorScreen(host, a.id)) }
        Hold.attach(c) { _, _ -> menu(c, a) }
        if (first == null) first = c to a
        shown.add(Shown(key(a), glass, c, time, nameView, stateView, dot))
        return c
    }

    /** When it rings, in a few words ("In 7 h 20 min", "Skipping Tue", "Off"), and whether it's out of the usual. */
    private fun stateLine(a: Alarm, now: Long): Pair<String, Boolean> {
        val skipping = a.on && (Alarms.skipping(a, now) || a.snoozedTo > now)
        return Alarms.state(ctx, a, now) to skipping
    }

    private fun describe(a: Alarm, line: String) = "Alarm at ${Words.hm(a.hour, a.minute, Words.h24(ctx))}, " +
        a.name.ifEmpty { if (a.repeats) Days.words(a.days, Words.weekStart(ctx)) else "Alarm" } + ", $line"

    private var first: Pair<View, Alarm>? = null
    private var band: Band? = null

    /** Opens the band's details, as a hold would (for screenshots). */
    fun demoDay() { band?.let { dayMenu(it) } }

    /** The band held: the day's light, what rings in it, and a new alarm or skipping the next. */
    private fun dayMenu(band: Band): Held {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val alarms = Store.alarms(ctx)
        val next = Next.soonest(alarms, now, zone)
        val f = ArrayList<Pair<String, String>>()
        band.sun()?.let { (rise, set) ->
            f.add(Words.clock(ctx, rise) to "Sunrise")
            f.add(Words.clock(ctx, set) to "Sunset")
            val m = ((set - rise) / 60_000L).toInt().coerceAtLeast(0)
            f.add("${m / 60} h ${m % 60} min" to "Daylight")
        }
        val rings = Next.between(alarms, now, now + 24 * 3600_000L, zone).size
        f.add(rings.toString() to if (rings == 1) "Alarm in 24 h" else "Alarms in 24 h")
        if (next != null) {
            f.add(Words.clock(ctx, next.second) to "Next rings")
            f.add(Words.until(next.second - now).removePrefix("in ") to "Sleep if you go now")
        }
        val running = Store.timers(ctx).count { it.running }
        if (running > 0) f.add(running.toString() to if (running == 1) "Timer running" else "Timers running")
        val rows = ArrayList<MenuPop.Row>()
        rows.add(MenuPop.Row("New alarm", Glyphs.G.PLUS) { create(band) })
        if (next != null && next.first.repeats && !Alarms.skipping(next.first, now)) rows.add(MenuPop.Row("Skip the next one", Glyphs.G.SKIP) {
            Alarms.skipNext(ctx, next.first.id)
            host.undo.show("Skipped the ${Words.clock(ctx, next.second)} alarm") { Alarms.unskip(ctx, next.first.id) }
        })
        val sub = "Here, " + Words.clock(ctx, now) + " now"
        return MenuPop(ctx, band, rows, host::note, beside = true, header = Facts.view(ctx, "The next 24 hours", sub, f)).also { it.open(home) }
    }

    /** Opens the first card's menu, as a hold would (for screenshots). */
    fun demoMenu() { first?.let { (v, a) -> menu(v, a) } }

    private fun said(a: Alarm) {
        val at = Next.ring(Store.alarm(ctx, a.id) ?: a, System.currentTimeMillis(), ZoneId.systemDefault()) ?: return
        host.note("Rings in " + Words.until(at - System.currentTimeMillis()))
    }

    private fun menu(anchor: View, a: Alarm): Held {
        val now = System.currentTimeMillis()
        val rows = ArrayList<MenuPop.Row>()
        if (a.on && a.repeats) {
            if (Alarms.skipping(a, now)) rows.add(MenuPop.Row("Don't skip", Glyphs.G.UNDO) { Alarms.unskip(ctx, a.id); said(a) })
            else rows.add(MenuPop.Row("Skip the next one", Glyphs.G.SKIP) {
                Alarms.skipNext(ctx, a.id)
                val after = Store.alarm(ctx, a.id)?.let { Next.ring(it, now, ZoneId.systemDefault()) }
                host.undo.show("Skipped. Next: " + (after?.let { Words.day(it, now) + ", " + Words.clock(ctx, it) } ?: "none")) { Alarms.unskip(ctx, a.id) }
            })
        }
        if (a.snoozedTo > now) rows.add(MenuPop.Row("Stop the snooze", Glyphs.G.SNOOZE) {
            Store.edit(ctx, "snooze off") { l -> l.firstOrNull { it.id == a.id }?.let { it.snoozedTo = 0L; if (!it.repeats) it.on = false } }
        })
        rows.add(MenuPop.Row(if (a.on) "Turn off" else "Turn on", if (a.on) Glyphs.G.CLOSE else Glyphs.G.CHECK) {
            Alarms.turn(ctx, a.id, !a.on)
            if (!a.on) said(a)
        })
        rows.add(MenuPop.Row("Change", Glyphs.G.EDIT) { host.push(EditorScreen(host, a.id)) })
        rows.add(MenuPop.Row("Delete", Glyphs.G.TRASH, Retro.BRICK, gap = true) { delete(a.id) })
        return MenuPop(ctx, anchor, rows, host::note, beside = true, header = facts(a, now)).also { it.open(home) }
    }

    /** What a held alarm says about itself: when it rings next, how long till then, its days, sound and snooze. */
    private fun facts(a: Alarm, now: Long): View {
        val zone = ZoneId.systemDefault()
        val h24 = Words.h24(ctx)
        val at = if (a.on) Next.ring(a, now, zone) else null
        val prefs = ChimeApp.prefs(ctx)
        val f = ArrayList<Pair<String, String>>()
        if (at != null) {
            f.add(Words.day(at, now).replaceFirstChar { it.uppercase() } to "Rings")
            f.add(Words.until(at - now).removePrefix("in ") to "From now")
        }
        f.add((if (a.repeats) Days.words(a.days, Words.weekStart(ctx)) else "Once") to "Days")
        f.add("${if (a.snooze > 0) a.snooze else prefs.snooze} min" to "Snooze")
        f.add(Sounds.nameOf(a.sound, a.soundName) to "Sound")
        f.add((if (a.gentle) "Gently" else "At once") + (if (a.vibrate) ", buzzing" else "") to "Rises")
        val sub = if (at != null) Alarms.state(ctx, a, now) else "Off"
        return Facts.view(ctx, Words.hm(a.hour, a.minute, h24) + if (a.name.isNotEmpty()) " · " + a.name else "", sub, f,
            if (a.on) Retro.MUSTARD else Retro.DIM)
    }

    private fun delete(id: Long) {
        val gone = Store.remove(ctx, id) ?: return
        Buzz.buzz(home, Buzz.Kind.CONFIRM)
        host.undo.show("Alarm deleted") { Store.put(ctx, gone, "undo delete") }
    }
}

/** The mustard dot on an alarm's card: on or off, tapped. */
@SuppressLint("ViewConstructor")
class OnDot(ctx: Context, private var on: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val k = Motion.pop(if (on) 1f else 0f)

    init {
        Ui.pressable(this, 0.8f)
        contentDescription = if (on) "On" else "Off"
        setOnClickListener {
            on = !on
            contentDescription = if (on) "On" else "Off"
            Buzz.buzz(this, if (on) Buzz.Kind.TICK else Buzz.Kind.SOFT)
            k.to(if (on) 1f else 0f)
            Motion.run(this, k, { invalidate() })
            // The card follows once the dot has had its moment.
            postDelayed({ onChange(on) }, 180L)
        }
    }

    /** Turned from elsewhere (the card's menu): it fills or empties as if tapped. */
    fun set(now: Boolean) {
        if (now == on) return
        on = now
        contentDescription = if (on) "On" else "Off"
        k.to(if (on) 1f else 0f)
        if (Motion.on) Motion.run(this, k, { invalidate() }) else { k.snap(k.target); invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val v = k.value.coerceIn(0f, 1.2f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * d
        p.color = Retro.withAlpha(Retro.INK, 0.3f + 0.2f * (1f - v.coerceAtMost(1f)))
        c.drawCircle(cx, cy, 9 * d, p)
        if (v > 0.01f) {
            p.style = Paint.Style.FILL
            p.color = Retro.MUSTARD
            c.drawCircle(cx, cy, 9 * d * v, p)
        }
    }
}

/**
 * The day as a band, always 5 AM to 5 AM: the sun's path as one wave (as Pane's sun arc: dashed, solid up to
 * now), over a faint horizon by day and just under it by night, worked out on the phone for where its time
 * zone is; the sun where it is (or the moon by night); alarms of the next 24 hours as mustard dots on the
 * horizon with their times under them (one before now rings tomorrow morning; a skipped one hollow), timers
 * ending as teal dots.
 */
@SuppressLint("ViewConstructor")
class Band(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val glass = Glass(22 * d, d)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dayFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nightFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bodyMedium; fontFeatureSettings = "tnum" }
    private val dash = android.graphics.DashPathEffect(floatArrayOf(2.5f * d, 4.5f * d), 0f)
    private val wave = android.graphics.Path()
    private val gone = android.graphics.Path()
    private val area = android.graphics.Path()
    private val moon = android.graphics.Path()
    private val bite = android.graphics.Path()
    private val rf = RectF()
    private var now = 0L
    private var zone: ZoneId = ZoneId.systemDefault()
    private var startMs = 0L
    private var endMs = 0L
    private var rise = 0L
    private var set = 0L
    private var sun = false
    private val pins = ArrayList<Pair<Long, Boolean>>()   // where (folded into the day), skipped
    private val dots = ArrayList<Long>()
    private var h24 = true
    private var shadedFor = -1f
    /** Opening: the day draws itself in from 5 AM, the sun travelling along it up to now, easing in and out. */
    private val grow = Motion.Glide(1900f)
    /** Where now really is while the day draws in (the travelling light is only on its way there). */
    private var trueNow = 0L
    private val growClock = Motion.Clock()

    init { background = glass }

    fun reveal() {
        if (!Motion.on) return
        grow.start(200L)
        growClock.rest()
        postInvalidateOnAnimation()
    }

    /** Today's sunrise and sunset, if the sun rises and sets here today. */
    fun sun(): Pair<Long, Long>? = if (sun) rise to set else null

    fun set(alarms: List<Alarm>, timers: List<Timer>, now: Long, zone: ZoneId) {
        this.now = now
        this.zone = zone
        h24 = Words.h24(context)
        val here = Instant.ofEpochMilli(now).atZone(zone)
        var day = here.toLocalDate()
        if (here.hour < 5) day = day.minusDays(1)
        val start = day.atTime(5, 0).atZone(zone)
        startMs = start.toInstant().toEpochMilli()
        endMs = start.plusDays(1).toInstant().toEpochMilli()
        val city = Cities.home(context, zone, now)
        val times = Cities.sunTimes(day, city.lat, city.lon, zone)
        sun = times != null
        if (times != null) {
            val midnight = day.atStartOfDay(zone)
            rise = midnight.plusMinutes(times.first.toLong()).toInstant().toEpochMilli()
            set = midnight.plusMinutes(times.second.toLong()).toInstant().toEpochMilli()
        }
        pins.clear()
        dots.clear()
        // What rings after this band's end (tomorrow morning) is drawn at its time of day, before now.
        fun fold(t: Long) = if (t >= endMs) t - (endMs - startMs) else t
        val end = now + 24 * 3600_000L
        for ((_, t) in Next.between(alarms, now, end, zone)) pins.add(fold(t) to false)
        for (a in alarms) if (a.on && a.skip in (now + 1) until end) pins.add(fold(a.skip) to true)
        val el = android.os.SystemClock.elapsedRealtime()
        for (t in timers) if (t.running) { val at = now + (t.endsAt - el); if (at in now until end) dots.add(fold(at)) }
        val n = pins.count { !it.second }
        contentDescription = (when (n) { 0 -> "No alarms in the next 24 hours"; 1 -> "1 alarm in the next 24 hours"; else -> "$n alarms in the next 24 hours" }) +
            if (sun) ". Sunrise ${Words.clock(context, rise)}, sunset ${Words.clock(context, set)}" else ""
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (184 * d).toInt())

    private val left get() = 18 * d
    private val right get() = width - 18 * d
    private fun x(t: Long): Float = left + (right - left) * ((t - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1L))

    private val horizon get() = 112 * d
    private val sky get() = 66 * d
    private val deep get() = 20 * d

    /** Where the sun is at [t]: a hump over the horizon from sunrise to sunset, a shallow dip under it by night. */
    private fun y(t: Long): Float {
        if (!sun) return horizon
        if (t in rise..set) return horizon - sky * kotlin.math.sin(Math.PI * (t - rise) / (set - rise).coerceAtLeast(1L)).toFloat()
        val day = 24 * 3600_000L
        val (a, b) = if (t < rise) (set - day) to rise else set to (rise + day)
        return horizon + deep * kotlin.math.sin(Math.PI * (t - a) / (b - a).coerceAtLeast(1L)).toFloat()
    }

    /**
     * The day as the sun goes: a dashed line over the band, crossing a faint horizon at sunrise and sunset,
     * warm above it and cool below. The part of the day gone is drawn solid, with the sun (or, by night,
     * the moon over a dim sun) at now. Alarms sit on the horizon as dots with their times under them;
     * timers ending as small teal dots. A few hours along the bottom; sunrise and sunset where they happen.
     */
    override fun onDraw(c: Canvas) {
        if (now == 0L) return
        val realNow = now
        val gk = if (grow.running) {
            if (grow.step(growClock.dt())) postInvalidateOnAnimation()
            grow.value
        } else 1f
        // While it draws in, "now" travels from the band's start.
        now = startMs + ((realNow - startMs) * gk).toLong()
        trueNow = realNow
        try { drawBand(c, gk) } finally { now = realNow }
    }

    private fun drawBand(c: Canvas, gk: Float) {
        val l = left
        val r = right
        val hz = horizon
        val nowX = x(now)
        val span = endMs - startMs
        val steps = 96

        // The wave, and the light it holds: warm over the horizon, cool under it.
        wave.reset(); gone.reset(); area.reset()
        for (k in 0..steps) {
            val t = startMs + span * k / steps
            val px = x(t); val py = y(t)
            if (k == 0) { wave.moveTo(px, py); area.moveTo(px, hz); area.lineTo(px, py) } else { wave.lineTo(px, py); area.lineTo(px, py) }
            if (t <= now) { if (k == 0) gone.moveTo(px, py) else gone.lineTo(px, py) }
        }
        gone.lineTo(nowX, y(now))
        area.lineTo(r, hz); area.close()
        if (shadedFor != hz) {
            shadedFor = hz
            dayFill.shader = android.graphics.LinearGradient(0f, hz - sky, 0f, hz, Retro.withAlpha(Retro.MUSTARD, 0.22f), Retro.withAlpha(Retro.MUSTARD, 0.02f), android.graphics.Shader.TileMode.CLAMP)
            nightFill.shader = android.graphics.LinearGradient(0f, hz, 0f, hz + deep, Retro.withAlpha(Retro.TEAL, 0.04f), Retro.withAlpha(Retro.TEAL, 0.24f), android.graphics.Shader.TileMode.CLAMP)
        }
        if (sun) {
            c.save(); c.clipRect(l, 0f, r, hz); c.drawPath(area, dayFill); c.restore()
            c.save(); c.clipRect(l, hz, r, height.toFloat()); c.drawPath(area, nightFill); c.restore()
        }
        // The horizon.
        p.color = Retro.withAlpha(Retro.INK, 0.14f)
        c.drawRect(l, hz - 0.5f * d, r, hz + 0.5f * d, p)
        // What's to come, dashed; what's gone, solid.
        line.pathEffect = dash
        line.strokeWidth = 1.5f * d
        line.color = Retro.withAlpha(Retro.INK, 0.28f)
        c.drawPath(wave, line)
        line.pathEffect = null
        line.strokeWidth = 2.4f * d
        line.color = Retro.withAlpha(Retro.MUSTARD, 0.9f)
        c.drawPath(gone, line)

        // While the day draws in, the sun travels along it, easing out to rest where now is: it is the marker
        // for now all the way (by day it grows into the sun; by night it dims as the moon comes up over it).
        val ak = ((gk - 0.55f) / 0.45f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        drawNow(c, nowX, ak)
        drawRest(c, gk)
    }

    private fun drawNow(c: Canvas, nowX: Float, arrived: Float) {
        val hz = horizon
        val ny = y(now)
        val day = !sun || trueNow in rise..set
        if (day) {
            val g = 18 * d + 8 * d * arrived
            glow.shader = android.graphics.RadialGradient(nowX, ny, g, Retro.withAlpha(Retro.MUSTARD, 0.4f + 0.05f * arrived), Retro.withAlpha(Retro.MUSTARD, 0f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(nowX, ny, g, glow)
            p.color = Retro.MUSTARD
            c.drawCircle(nowX, ny, (4.5f + 2.5f * arrived) * d, p)
        } else {
            // The sun under the horizon, dim; the moon up over it (coming in as the sun gets there).
            if (arrived < 1f) {
                glow.shader = android.graphics.RadialGradient(nowX, ny, 18 * d, Retro.withAlpha(Retro.MUSTARD, 0.4f * (1f - arrived)), Retro.withAlpha(Retro.MUSTARD, 0f), android.graphics.Shader.TileMode.CLAMP)
                c.drawCircle(nowX, ny, 18 * d, glow)
            }
            p.color = Retro.withAlpha(Retro.MUSTARD, 1f - 0.45f * arrived)
            c.drawCircle(nowX, ny, (4.5f - 0.5f * arrived) * d, p)
            if (arrived <= 0.01f) return
            if (arrived < 1f) c.saveLayerAlpha(0f, 0f, width.toFloat(), ny, (255 * arrived).toInt())
            drawMoon(c, nowX, ny)
            if (arrived < 1f) c.restore()
        }
    }

    private fun drawMoon(c: Canvas, nowX: Float, ny: Float) {
        val hz = horizon
        run {
            val my = hz - 44 * d
            glow.shader = android.graphics.RadialGradient(nowX, my, 22 * d, Retro.withAlpha(Retro.INK, 0.16f), Retro.withAlpha(Retro.INK, 0f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(nowX, my, 22 * d, glow)
            moon.reset(); bite.reset()
            moon.addCircle(nowX, my, 8 * d, android.graphics.Path.Direction.CW)
            bite.addCircle(nowX + 4.5f * d, my - 3 * d, 7 * d, android.graphics.Path.Direction.CW)
            moon.op(bite, android.graphics.Path.Op.DIFFERENCE)
            p.color = Retro.withAlpha(Retro.INK, 0.85f)
            c.drawPath(moon, p)
            // A faint line down from the moon to where now is on the day.
            p.color = Retro.withAlpha(Retro.INK, 0.1f)
            c.drawRect(nowX - 0.5f * d, my + 12 * d, nowX + 0.5f * d, ny - 6 * d, p)
        }
    }

    private fun drawRest(c: Canvas, gk: Float) {
        val l = left
        val r = right
        val hz = horizon

        // Sunrise and sunset along the top, each over where it happens, a dotted line down to its crossing.
        if (sun) {
            for ((t, name) in listOf(rise to "Sunrise", set to "Sunset")) {
                val tx = x(t)
                val time = Words.clock(context, t)
                words.textSize = 11 * d
                val w = maxOf(words.measureText(time), words.measureText(name))
                val lx = (tx - w / 2).coerceIn(l, r - w)
                words.textAlign = Paint.Align.LEFT
                words.color = Retro.FAINT
                words.textSize = 10 * d
                c.drawText(name, lx, 20 * d, words)
                words.textSize = 11 * d
                words.color = Retro.DIM
                c.drawText(time, lx, 34 * d, words)
                line.pathEffect = dash
                line.strokeWidth = 1 * d
                line.color = Retro.withAlpha(Retro.INK, 0.14f)
                c.drawLine(tx, 42 * d, tx, hz - 4 * d, line)
                line.pathEffect = null
            }
        }

        // A few hours along the bottom.
        words.textSize = 10.5f * d
        words.textAlign = Paint.Align.CENTER
        words.color = Retro.FAINT
        val first = Instant.ofEpochMilli(startMs).atZone(zone)
        for (i in 1..23) {
            val h = first.plusHours(i.toLong())
            if (h.hour % 6 != 0) continue
            val hx = x(h.toInstant().toEpochMilli())
            val label = if (h24) h.hour.toString().padStart(2, '0') + ":00" else when (h.hour) { 0 -> "Midnight"; 12 -> "Noon"; else -> Words.hm(h.hour, 0, false).replace(":00", "") }
            c.drawText(label, hx, height - 12 * d, words)
            p.color = Retro.withAlpha(Retro.INK, 0.12f)
            c.drawRect(hx - 0.5f * d, hz + 3 * d, hx + 0.5f * d, hz + 7 * d, p)
        }

        // Timers ending (they, the alarms and the hours come in as the day finishes drawing).
        val ak = ((gk - 0.6f) / 0.4f).coerceIn(0f, 1f)
        if (ak < 1f) c.saveLayerAlpha(0f, hz - 12 * d, width.toFloat(), height.toFloat(), (255 * ak).toInt())
        for (t in dots) {
            p.color = Retro.BG; c.drawCircle(x(t), hz, 5 * d, p)
            p.color = Retro.TEAL; c.drawCircle(x(t), hz, 3.5f * d, p)
        }

        // Alarms: dots on the horizon, their times under them in a row of their own.
        words.textSize = 11.5f * d
        var lastEnd = -1e9f
        for ((t, skipped) in pins.sortedBy { it.first }) {
            val px = x(t)
            p.color = Retro.BG
            c.drawCircle(px, hz, 6.5f * d, p)
            if (skipped) {
                line.strokeWidth = 1.5f * d
                line.color = Retro.withAlpha(Retro.MUSTARD, 0.7f)
                c.drawCircle(px, hz, 4 * d, line)
                continue
            }
            p.color = Retro.MUSTARD
            c.drawCircle(px, hz, 4.5f * d, p)
            val label = Words.clock(context, t)
            val w = words.measureText(label) + 14 * d
            val cx = px.coerceIn(l + w / 2, r - w / 2)
            if (cx - w / 2 < lastEnd + 4 * d) continue
            rf.set(cx - w / 2, hz + 16 * d, cx + w / 2, hz + 36 * d)
            p.color = Retro.withAlpha(Retro.MUSTARD, 0.16f)
            c.drawRoundRect(rf, 10 * d, 10 * d, p)
            words.color = Retro.INK
            words.textAlign = Paint.Align.CENTER
            c.drawText(label, cx, hz + 30 * d, words)
            lastEnd = cx + w / 2
        }
        if (ak < 1f) c.restore()
    }
}

/** Holds the room coming in during a swipe: as tall as it wants, its foot [gap] up from the bottom, as the page's words sit. */
/** How much of the finger's pull the page takes as it's pulled up. */
private const val LIFT_GIVE = 0.55f

class PeekFrame(ctx: Context) : android.view.ViewGroup(ctx) {
    var gap = 0

    override fun onMeasure(w: Int, h: Int) {
        val c = if (childCount > 0) getChildAt(0) else null
        c?.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val c = if (childCount > 0) getChildAt(0) else return
        val bottom = (b - t) - gap
        c.layout(0, bottom - c.measuredHeight, c.measuredWidth, bottom)
    }
}
