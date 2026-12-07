package com.theprobyte.clock

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout

/** The pages of Settings. */
enum class SettingsPage(val title: String) {
    RINGING("Ringing"),
    TIME("Days and hours"),
    SURE("Ringing for sure"),
    LOOK("Look"),
    FEEL("Feel"),
    UPDATES("Updates"),
    HELP("Help"),
}

/** Every setting, and the words it can be found by. */
object SettingsIndex {
    class Entry(val page: SettingsPage, val key: String, val title: String, val words: String)

    val all = listOf(
        Entry(SettingsPage.RINGING, "snooze", "Snooze", "snooze later minutes default"),
        Entry(SettingsPage.RINGING, "loud", "Always loud", "loud volume full max quiet silent high sound always"),
        Entry(SettingsPage.RINGING, "rise", "Gentle rise", "rise gentle quiet fade in volume loud slowly"),
        Entry(SettingsPage.RINGING, "length", "Rings for", "ring length long stop missed minutes timeout"),
        Entry(SettingsPage.RINGING, "timersound", "Timers' sound", "timer sound tone music spotify song done ring"),
        Entry(SettingsPage.RINGING, "songs", "Your Spotify songs", "spotify song music link name saved add forget"),
        Entry(SettingsPage.TIME, "week", "Week starts on", "week start monday sunday saturday first day"),
        Entry(SettingsPage.TIME, "hours", "24-hour time", "24 hour 12 am pm clock time format"),
        Entry(SettingsPage.TIME, "city", "Your city", "city home town where live location place sun sunrise sunset weather"),
        Entry(SettingsPage.SURE, "notify", "Notifications", "notifications permission ringing screen allow"),
        Entry(SettingsPage.SURE, "full", "Ringing screen over the lock screen", "full screen lock screen ringing permission allow"),
        Entry(SettingsPage.SURE, "battery", "Battery", "battery optimisation optimization doze restricted background"),
        Entry(SettingsPage.SURE, "app", "Default clock app", "default clock app assistant intents timer alarm"),
        Entry(SettingsPage.LOOK, "wall", "Colours", "colour color wallpaper theme palette photo accent bloom"),
        Entry(SettingsPage.LOOK, "font", "Title font", "font typeface serif retro grotesk mono thin titles"),
        Entry(SettingsPage.LOOK, "black", "Pure black", "black dark amoled oled background"),
        Entry(SettingsPage.LOOK, "frost", "Frosted dock", "frosted glass blur dock bottom bar"),
        Entry(SettingsPage.FEEL, "buzz", "Vibration", "haptics vibration buzz"),
        Entry(SettingsPage.UPDATES, "update", "Updates", "update check new version release download install latest"),
        Entry(SettingsPage.HELP, "gestures", "Gestures", "gestures hold swipe drag pull lower reach hidden tips how"),
        Entry(SettingsPage.HELP, "crash", "Crash log", "crash log error bug claude"),
        Entry(SettingsPage.HELP, "smooth", "Show smoothness", "smoothness smooth frames fps jank slow lag meter performance"),
    )

    fun search(q: String): List<Entry> {
        val words = Words.fold(q).split(' ').filter { it.isNotBlank() }
        return all.filter { e ->
            val hay = Words.fold(e.title + " " + e.words + " " + e.page.title)
            words.all { hay.contains(it) }
        }
    }
}

/** Shared bits for Settings pages: rounded groups of rows with hairlines between, glass tiles and cards (as in Vault). */
object SettingsUi {
    fun group(ctx: Context, rows: List<View>): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        val g = Ui.vbox(ctx)
        g.background = Glass(22 * d, d)
        g.setPadding((18 * d).toInt(), (2 * d).toInt(), (14 * d).toInt(), (2 * d).toInt())
        for ((i, r) in rows.withIndex()) {
            if (i > 0) g.addView(View(ctx).apply { setBackgroundColor(Retro.withAlpha(Retro.INK, 0.08f)) }, Ui.lp(h = d.toInt().coerceAtLeast(1)))
            if (r is LinearLayout && r.minimumHeight == 0) r.minimumHeight = (58 * d).toInt()
            g.addView(r, Ui.lp())
        }
        return g
    }

    /** A row that opens something: a "›" on the right. */
    fun link(ctx: Context, title: String, sub: String?, onClick: (View) -> Unit): LinearLayout =
        Ui.row(ctx, title, sub, Ui.text(ctx, "›", 22f, Fonts.body, Retro.DIM), onClick)

    /** A page of Settings as a glass tile, lit from inside in its icon's colour: the icon, the name, and how it's set. */
    fun tile(ctx: Context, glyph: Glyphs.G, color: Int, name: String, blurb: String, onClick: (View) -> Unit): View {
        val d = ctx.resources.displayMetrics.density
        val t = Ui.vbox(ctx)
        t.background = Glass(24 * d, d).apply { glow = color; glowX = 31 * d; glowY = 31 * d }
        t.setPadding((16 * d).toInt(), (16 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
        t.minimumHeight = (132 * d).toInt()
        t.addView(GlyphView(ctx, glyph, color), LinearLayout.LayoutParams((30 * d).toInt(), (30 * d).toInt()))
        // Space, not a plain View: a plain one measures to all the room offered, and the tiles could grow to the screen's height.
        t.addView(android.widget.Space(ctx), LinearLayout.LayoutParams(1, 0, 1f).apply { topMargin = (14 * d).toInt() })
        t.addView(Ui.text(ctx, name, 16f, Fonts.bodyMedium, Retro.INK).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
        t.addView(Ui.text(ctx, blurb, 12.5f, Fonts.body, Retro.DIM).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, Ui.lp(top = (2 * d).toInt()))
        Ui.pressable(t, 0.96f)
        t.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); onClick(it) }
        return t
    }

    /** A status card at the top of Settings: something big to read ([big]), then what it is and how it's going. */
    fun card(ctx: Context, big: View, name: String, blurb: String, glow: Int? = null, onClick: (View) -> Unit): View {
        val d = ctx.resources.displayMetrics.density
        val t = Ui.vbox(ctx)
        t.background = Glass(24 * d, d, null, Glass.Depth.FLOAT).apply { this.glow = glow; glowX = 38 * d; glowY = 36 * d }
        t.setPadding((16 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
        t.addView(big)
        t.addView(Ui.text(ctx, name, 14f, Fonts.bodyMedium, Retro.INK).apply { isSingleLine = true })
        t.addView(Ui.text(ctx, blurb, 12.5f, Fonts.body, Retro.DIM).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, Ui.lp(top = (1 * d).toInt()))
        Ui.pressable(t, 0.96f)
        t.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); onClick(it) }
        return t
    }

    /** Brings a setting to your eye after a search: it glows mustard, then fades. */
    fun pulse(v: View) {
        val d = v.resources.displayMetrics.density
        val bg = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 14 * d; setColor(Retro.withAlpha(Retro.MUSTARD, 0.28f)) }
        v.background = bg
        val a = android.animation.ValueAnimator.ofInt(255, 0)
        a.duration = 1500
        a.addUpdateListener { bg.alpha = it.animatedValue as Int }
        a.start()
        Buzz.buzz(v, Buzz.Kind.SOFT)
    }

    fun ago(t: Long): String = if (t <= 0L) "never" else Ago.say(t)
}

/** A line drawing from [Glyphs], in one colour, for a Settings tile. */
class GlyphView(ctx: Context, private val g: Glyphs.G, color: Int) : View(ctx) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = 1.8f * resources.displayMetrics.density
    }

    override fun onDraw(c: android.graphics.Canvas) {
        Glyphs.draw(c, g, width / 2f, height / 2f, width.toFloat(), paint)
    }
}

/**
 * The colours in use now, as Bloom's stripe (the strongest deepened, then the strongest three), with
 * red after a gap: so they can be checked against Bloom's home screen.
 */
class InUse(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val clip = android.graphics.Path()
    private val rf = android.graphics.RectF()

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((4 * 26 * d + 22 * d).toInt(), (24 * d).toInt())

    override fun onDraw(c: android.graphics.Canvas) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(Retro.MUSTARD, hsv)
        hsv[2] *= 0.61f
        val stripe = intArrayOf(android.graphics.Color.HSVToColor(hsv), Retro.MUSTARD, Retro.TEAL, Retro.ORANGE)
        val seg = 26 * d
        val cy = height / 2f
        rf.set(d, cy - 4 * d, d + 4 * seg, cy + 4 * d)
        clip.reset()
        clip.addRoundRect(rf, 4 * d, 4 * d, android.graphics.Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        for ((k, col) in stripe.withIndex()) {
            paint.color = col
            c.drawRect(d + k * seg, rf.top, d + (k + 1) * seg, rf.bottom, paint)
        }
        c.restore()
        paint.color = Retro.BRICK
        c.drawCircle(rf.right + 15 * d, cy, 5 * d, paint)
    }
}

/** Settings: two cards that say how things are, then every page as a glass tile, two by two. Search is in the dock. */
@SuppressLint("ViewConstructor")
class SettingsScreen(host: MainActivity) : Screen(host) {
    private val d = resources.displayMetrics.density
    private val page = Page(context, bottomAlign = true)
    private val list = Ui.vbox(context)
    private val search = Ui.input(context, "Search settings")
    private var built = false

    init {
        val head = Ui.vbox(context)
        head.setPadding((4 * d).toInt(), (28 * d).toInt(), 0, (18 * d).toInt())
        head.addView(Ui.title(context, "Settings", 36f))
        head.addView(Ui.text(context, "Chime ${BuildInfo.version(context)} · online only for updates and the weather", 13f, Fonts.body, Retro.DIM), Ui.lp(top = (2 * d).toInt()))
        page.content.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), (10 * d).toInt())
        page.content.addView(head, Ui.lp())
        page.content.addView(list, Ui.lp())

        val bar = Ui.hbox(context)
        bar.addView(RoundButton(context, Glyphs.G.BACK) { host.pop() })
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = build(false)
        })
        search.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        val lead = GlyphTap(context, Glyphs.G.SEARCH, Retro.DIM) { host.showKeyboard(search) }
        val pill = Ui.pill(context, null, search)
        pill.addView(lead, 0, LinearLayout.LayoutParams((26 * d).toInt(), (40 * d).toInt()).apply { rightMargin = (6 * d).toInt() })
        pill.minimumHeight = (52 * d).toInt()
        bar.addView(pill, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = (10 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))
    }

    override fun onShown() {
        // Things can change while away (an update found, the notes role given): it always rebuilds.
        build(!built)
        built = true
    }

    override fun onBack(): Boolean {
        if (search.text.isNotEmpty()) { search.setText(""); host.hideKeyboard(); return true }
        return false
    }

    /** Types into search, as you would (for screenshots). */
    fun demoSearch(q: String) = search.setText(q)

    private fun open(p: SettingsPage, focus: String? = null) { host.hideKeyboard(); host.push(SettingsPageScreen(host, p, focus)) }

    private fun build(animate: Boolean) {
        list.removeAllViews()
        val q = search.text.toString().trim()
        if (q.isNotEmpty()) {
            val hits = SettingsIndex.search(q)
            if (hits.isEmpty()) {
                list.addView(Ui.text(context, "Nothing matches “$q”", 15f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
                return
            }
            val rows = hits.map { e -> SettingsUi.link(context, e.title, e.page.title) { open(e.page, e.key) } }
            list.addView(SettingsUi.group(context, rows), Ui.lp(bottom = (10 * d).toInt()))
            Motion.enter(rows, step = 22L)
            return
        }
        val prefs = ChimeApp.prefs(context)
        val parts = ArrayList<View>()

        // How things are: the next alarm, and which version this is.
        val cards = Ui.hbox(context)
        cards.gravity = Gravity.TOP
        val next = Book.nextAlarm(context)
        val big = Ui.text(context, next?.let { Words.clock(context, it.second) } ?: "None", 30f, Fonts.display, Retro.INK).apply { fontFeatureSettings = "tnum" }
        val sure = Sure.allGood(context)
        cards.addView(SettingsUi.card(context, big, "Next alarm",
            if (!sure) "Something needs allowing" else next?.let { "in " + Words.until(it.second - System.currentTimeMillis()) } ?: "Nothing booked",
            if (sure) Retro.TEAL else Retro.BRICK) { open(SettingsPage.SURE) },
            LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = (10 * d).toInt() })
        val ver = Ui.text(context, BuildInfo.version(context), 22f, Fonts.display, Retro.INK).apply { setPadding(0, (8 * d).toInt(), 0, (6 * d).toInt()) }
        val f = Updater.found
        cards.addView(SettingsUi.card(context, ver, "Updates", if (f != null) "0.1.${f.build} is ready" else "Checked " + SettingsUi.ago(prefs.lastUpdateCheck),
            if (f != null) Retro.MUSTARD else null) { open(SettingsPage.UPDATES) },
            LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        list.addView(cards, Ui.lp(bottom = (10 * d).toInt()))
        parts.add(cards)

        val tiles = listOf(
            SettingsUi.tile(context, Glyphs.G.BELL, Retro.MUSTARD, "Ringing", "Snooze ${prefs.snooze} min · rings ${prefs.ringFor} min") { open(SettingsPage.RINGING) },
            SettingsUi.tile(context, Glyphs.G.CALENDAR, Retro.TEAL, "Days and hours", (if (Words.h24(context)) "24-hour" else "12-hour") + " · week from " + Words.dayName(Words.weekStart(context))) { open(SettingsPage.TIME) },
            SettingsUi.tile(context, Glyphs.G.CHECK, if (sure) Retro.AVOCADO else Retro.BRICK, "Ringing for sure", if (sure) "All allowed" else "Something needs allowing") { open(SettingsPage.SURE) },
            SettingsUi.tile(context, Glyphs.G.EYE, Retro.ORANGE, "Look", if (prefs.wallColors) "Colours from your wallpaper" else "Colours, font, black") { open(SettingsPage.LOOK) },
            SettingsUi.tile(context, Glyphs.G.VIBRATE, Retro.AVOCADO, "Feel", listOf("No vibration", "One buzz", "Stronger buzzes")[prefs.haptics.coerceIn(0, 2)]) { open(SettingsPage.FEEL) },
            SettingsUi.tile(context, Glyphs.G.CODE, Retro.ORANGE, "Help", "Gestures, crash log") { open(SettingsPage.HELP) },
        )
        for (i in tiles.indices step 2) {
            val row = Ui.hbox(context)
            row.gravity = Gravity.TOP
            row.addView(tiles[i], LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { rightMargin = (10 * d).toInt() })
            row.addView(tiles.getOrNull(i + 1) ?: View(context), LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
            list.addView(row, Ui.lp(bottom = (10 * d).toInt()))
            parts.add(row)
        }
        if (animate) Motion.enter(parts)
    }
}

/** One page of Settings. [focus] is a setting to scroll to and pulse (from search). */
@SuppressLint("ViewConstructor")
class SettingsPageScreen(host: MainActivity, private val which: SettingsPage, private val focus: String? = null) : Screen(host) {
    private val d = resources.displayMetrics.density
    private val page = Page(context, bottomAlign = true)
    private val list = Ui.vbox(context)
    private val keyed = HashMap<String, View>()
    private val prefs = ChimeApp.prefs(context)
    private val main = Handler(Looper.getMainLooper())
    private var built = false

    // Updates: what it says, and the button (Check, then Update, then its progress).
    private val updateWords = Ui.text(context, "", 13.5f, Fonts.body, Retro.DIM)
    private val updateRing = RingView(context)
    private val updateButton = Ui.button(context, "Check for updates", filled = true, glyph = Glyphs.G.DOWNLOAD) { updateTapped() }

    init {
        val head = Ui.vbox(context)
        head.setPadding((4 * d).toInt(), (28 * d).toInt(), 0, (18 * d).toInt())
        head.addView(Ui.title(context, which.title, 30f))
        page.content.setPadding((14 * d).toInt(), 0, (14 * d).toInt(), (10 * d).toInt())
        page.content.addView(head, Ui.lp())
        page.content.addView(list, Ui.lp())
        val bar = Ui.hbox(context)
        bar.addView(RoundButton(context, Glyphs.G.BACK) { host.pop() })
        bar.addView(Ui.text(context, "Settings", 14f, Fonts.body, Retro.DIM), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { leftMargin = (14 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))
    }

    override fun onShown() {
        build()
        if (!built) {
            built = true
            Motion.enter((0 until list.childCount).map { list.getChildAt(it) })
            focus?.let { k -> keyed[k]?.let { v -> postDelayed({
                var y = 0
                var p: View? = v
                while (p != null && p !== page.scroll) { y += p.top; p = p.parent as? View }
                page.scroll.smoothScrollTo(0, (y - 140 * d).toInt().coerceAtLeast(0))
                SettingsUi.pulse(v)
            }, 360) } }
            if (which == SettingsPage.UPDATES && Updater.found == null && !Updater.busy && focus == "check") updateTapped()
        }
    }

    private fun keep(key: String, v: View): View { keyed[key] = v; return v }

    /** A small glass pill at the end of a row, for something done to it (Turn off, Pick again). */
    private fun smallPill(word: String, color: Int = Retro.INK, run: () -> Unit): View {
        val t = Ui.text(context, word, 13.5f, Fonts.bodyMedium, color)
        t.gravity = Gravity.CENTER
        t.setPadding((14 * d).toInt(), (7 * d).toInt(), (14 * d).toInt(), (7 * d).toInt())
        t.background = Lens(d)
        Ui.pressable(t)
        t.setOnClickListener { Buzz.buzz(it, Buzz.Kind.TICK); run() }
        return t
    }

    private fun note(text: String): View = Ui.text(context, text, 13f, Fonts.body, Retro.DIM).apply {
        setPadding((6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt(), (14 * d).toInt())
    }

    private fun gap() = list.addView(View(context), Ui.lp(h = (12 * d).toInt()))
    private fun group(vararg rows: View) = list.addView(SettingsUi.group(context, rows.toList()), Ui.lp())
    private fun padded(v: View, bottom: Float = 14f) = v.apply { setPadding(0, (14 * d).toInt(), 0, (bottom * d).toInt()) }

    private fun build() {
        list.removeAllViews()
        keyed.clear()
        when (which) {
            SettingsPage.RINGING -> ringing()
            SettingsPage.TIME -> time()
            SettingsPage.SURE -> sure()
            SettingsPage.LOOK -> look()
            SettingsPage.FEEL -> feel()
            SettingsPage.UPDATES -> updates()
            SettingsPage.HELP -> help()
        }
    }

    // ---- Look ----

    private fun look() {
        group(keep("wall", padded(Ui.pillsRow(context, "Colours", listOf("Bloom's", "Wallpaper"), if (prefs.wallColors) 1 else 0) { v ->
            val on = v == 1
            if (on == prefs.wallColors) return@pillsRow
            val photo = prefs.wallPhotoColors
            when {
                !on -> { prefs.wallColors = false; Retro.applyRing(null); host.recreateToSettings(SettingsPage.LOOK) }
                photo != null -> { prefs.wallColors = true; Retro.applyRing(photo); host.recreateToSettings(SettingsPage.LOOK) }
                else -> pickWall()
            }
        }, 8f)),
            Ui.row(context, "In use now", null, InUse(context)),
            *(if (prefs.wallColors) arrayOf(keep("photo", SettingsUi.link(context, "Wallpaper photo", "Pick it again after changing your wallpaper") { pickWall() })) else emptyArray()))
        list.addView(note("Wallpaper asks for the photo on your home screen, then takes its colours the way Bloom does, background included. Only the colours are kept, never the photo. Red still means danger."), Ui.lp())
        group(keep("font", padded(Ui.pillsRow(context, "Title font", Fonts.NAMES, prefs.appFont.coerceIn(0, Fonts.NAMES.size - 1), { Fonts.face(it) }) { v ->
            if (v == prefs.appFont) return@pillsRow
            prefs.appFont = v
            host.recreateToSettings(SettingsPage.LOOK)
        })))
        list.addView(note("For titles and headings, as in Bloom. What you write stays in Outfit."), Ui.lp())
        group(
            keep("black", Ui.row(context, "Pure black", "The darkest look, kind at night. Chime redraws itself to switch",
                Toggle(context, prefs.pureBlack) { v -> prefs.pureBlack = v; Retro.pureBlack(v); host.recreateToSettings(SettingsPage.LOOK) })),
            keep("frost", Ui.row(context, "Frosted dock", "Things scroll under the bottom bar, softly blurred",
                Toggle(context, prefs.frostedDock) { v -> prefs.frostedDock = v; Page.frosted = v; Page.refreshAll(host.window.decorView) })),
        )
    }

    private fun pickWall() {
        host.pickPhoto { uri ->
            if (uri == null) { build(); return@pickPhoto }
            host.note("Reading its colours…")
            Thread {
                val colors = try { WallPalette.fromPhoto(context, uri) } catch (e: Exception) { null }
                main.post {
                    if (colors == null) {
                        host.note("That photo is mostly greys, so Chime keeps Bloom's colours")
                        build()
                        return@post
                    }
                    prefs.wallPhotoColors = colors
                    prefs.wallColors = true
                    Retro.applyRing(colors)
                    host.recreateToSettings(SettingsPage.LOOK)
                }
            }.start()
        }
    }

    // ---- Feel ----

    private fun feel() {
        group(
            keep("buzz", padded(Ui.pillsRow(context, "Vibration", listOf("Off", "One buzz", "Stronger"), prefs.haptics.coerceIn(0, 2)) { i ->
                prefs.haptics = i
                Buzz.buzz(list, Buzz.Kind.CONFIRM)
            })),
        )
        list.addView(note("For what you touch in Chime. An alarm's own vibration is set on the alarm."), Ui.lp())
    }

    // ---- Ringing ----

    private fun ringing() {
        val snoozes = listOf(5, 10, 15, 20, 30)
        val rises = listOf(0, 15, 30, 60, 120)
        val lengths = listOf(5, 10, 15, 20, 30)
        group(
            keep("snooze", padded(Ui.pillsRow(context, "Snooze", snoozes.map { "$it min" }, snoozes.indexOf(prefs.snooze).coerceAtLeast(0)) { i -> prefs.snooze = snoozes[i] })),
            keep("loud", Ui.row(context, "Always loud", "Alarms and timers ring at full volume, whatever the phone's alarm volume is. It's put back after",
                Toggle(context, prefs.loud) { v -> prefs.loud = v })),
            keep("rise", padded(Ui.pillsRow(context, "Gentle rise", listOf("Off", "15 s", "30 s", "1 min", "2 min"), rises.indexOf(prefs.rise).coerceAtLeast(0)) { i -> prefs.rise = rises[i] })),
            keep("length", padded(Ui.pillsRow(context, "Rings for", lengths.map { "$it min" }, lengths.indexOf(prefs.ringFor).coerceAtLeast(0)) { i -> prefs.ringFor = lengths[i] })),
            keep("timersound", SettingsUi.link(context, "Timers' sound", Sounds.nameOf(prefs.timerSound, prefs.timerSoundName)) { v ->
                SoundPick.open(host, this, v, prefs.timerSound, forTimers = true) { s, n -> prefs.timerSound = s; prefs.timerSoundName = n; build() }
            }),
        )
        list.addView(note("Snooze is what each alarm gives unless it has its own. An alarm's sound is chosen on the alarm; a Spotify song plays in Spotify, and the phone's alarm sound rings if it doesn't start. A gentle alarm starts quiet and rises to full over this time; always loud, full is the phone's loudest. After ringing this long, an alarm stops by itself and a note says you missed it."), Ui.lp())
        songs()
    }

    /** Your Spotify songs, named: each one is a sound any alarm or the timers can pick. */
    private fun songs() {
        val rows = ArrayList<View>()
        for ((uri, name) in prefs.songs) {
            val called = name.ifEmpty { Spotify.kindWords(uri) }
            rows.add(Ui.row(context, called, Spotify.kindWords(uri), smallPill("Change") { song(uri, called) }) { song(uri, called) })
        }
        rows.add(keep("songs", Ui.row(context, if (rows.isEmpty()) "Add a Spotify song" else "Add another", "Paste its link from Spotify and name it",
            GlyphView(context, Glyphs.G.PLUS, Retro.MUSTARD).apply { layoutParams = LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()) }) {
            SoundPick.spotify(host, this, "") { _, _ -> build() }
        }))
        list.addView(Ui.text(context, "Your Spotify songs", 13f, Fonts.bodyMedium, Retro.DIM).apply { setPadding((6 * d).toInt(), (4 * d).toInt(), 0, (8 * d).toInt()) }, Ui.lp())
        list.addView(SettingsUi.group(context, rows), Ui.lp())
        list.addView(note("Each song you name here (or from an alarm's sound) is one of the sounds every alarm can pick. Forgetting one leaves alarms that use it as they are."), Ui.lp())
    }

    private fun song(uri: String, called: String) {
        SoundPick.spotify(host, this, uri, called, forget = {
            val before = prefs.songs
            prefs.songs = before.filter { it.first != uri }
            build()
            host.undo.show("$called forgotten") { prefs.songs = before; build() }
        }) { _, _ -> build() }
    }

    // ---- Days and hours ----

    private fun time() {
        val starts = listOf(0, 1, 7, 6)
        group(
            keep("week", padded(Ui.pillsRow(context, "Week starts on", listOf("As the phone", "Monday", "Sunday", "Saturday"), starts.indexOf(prefs.weekStart).coerceAtLeast(0)) { i -> prefs.weekStart = starts[i] })),
            keep("hours", padded(Ui.pillsRow(context, "Hours", listOf("As the phone", "12-hour", "24-hour"), prefs.hours.coerceIn(0, 2)) { i -> prefs.hours = i; Notify.refresh(context) })),
            keep("city", SettingsUi.link(context, "Your city", Cities.home(context).name +
                if (prefs.homeCity.isEmpty()) " · from the phone's time zone" else "") { host.push(CityScreen(host, pick = true)) }),
        )
        list.addView(note("Now it's ${Words.clock(context, System.currentTimeMillis())}, and the week starts on ${Words.dayName(Words.weekStart(context))}."), Ui.lp())
    }

    // ---- Ringing for sure ----

    private fun sure() {
        val rows = ArrayList<View>()
        for (c in Sure.checks(context)) {
            val r = if (c.ok) Ui.row(context, c.title, c.okWords, GlyphView(context, Glyphs.G.CHECK, Retro.TEAL).apply { layoutParams = LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()) })
            else Ui.row(context, c.title, c.why, smallPill("Allow", Retro.MUSTARD) { c.fix(host) { build() } })
            rows.add(keep(c.key, r))
        }
        list.addView(SettingsUi.group(context, rows), Ui.lp())
        list.addView(note("Alarms are booked with Android's alarm clock, which the phone never holds back, and booked again after a restart, a new time or time zone, and an update. They ring before the phone is unlocked, too."), Ui.lp())
    }

    // ---- Updates ----

    private fun updates() {
        Ui.detach(updateWords); Ui.detach(updateButton); Ui.detach(updateRing)
        val box = Ui.vbox(context)
        box.setPadding(0, (14 * d).toInt(), 0, (14 * d).toInt())
        val top = Ui.hbox(context)
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(Ui.text(context, "Version ${BuildInfo.version(context)}", 16f, Fonts.bodyMedium), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        updateRing.visibility = if (Updater.busy) View.VISIBLE else View.GONE
        top.addView(updateRing, LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()))
        box.addView(top)
        box.addView(updateWords, Ui.lp(top = (2 * d).toInt(), bottom = (12 * d).toInt()))
        box.addView(updateButton, Ui.lp(h = (52 * d).toInt()))
        sayUpdate()
        group(keep("update", box),
            Ui.row(context, "Check by itself", "Every few hours, while Chime is open", Toggle(context, prefs.autoCheckUpdates) { prefs.autoCheckUpdates = it }),
            SettingsUi.link(context, "Every version", "On GitHub, with what changed") { host.launchOutside(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.PAGE))) },
        )
        list.addView(note("Updates come from Chime's own GitHub releases and must carry Chime's signature, so only your builds install. Your alarms stay as they are."), Ui.lp())
    }

    private fun sayUpdate() {
        val f = Updater.found
        when {
            Updater.busy -> {}
            f != null -> {
                updateWords.text = "Version 0.1.${f.build} is ready." + (whatsNew(f.notes)?.let { " $it" } ?: "")
                updateButton.swap("Update to 0.1.${f.build}", Glyphs.G.DOWNLOAD)
            }
            else -> updateWords.text = "Last checked " + SettingsUi.ago(prefs.lastUpdateCheck)
        }
    }

    private fun whatsNew(body: String): String? {
        val lines = body.lineSequence().map { it.trim().removePrefix("- ").removePrefix("* ") }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("Tap ") }.take(3).toList()
        return if (lines.isEmpty()) null else "New: " + lines.joinToString("; ")
    }

    private fun busy(on: Boolean) {
        updateRing.visibility = if (on) View.VISIBLE else View.GONE
        updateRing.spinning = on
        updateRing.invalidate()
    }

    private fun updateTapped() {
        val f = Updater.found
        if (f == null) {
            busy(true)
            Updater.check(context, force = true, said = { s -> updateWords.text = s; if (s != "Checking…") busy(false) }) { busy(false); sayUpdate() }
            return
        }
        busy(true)
        Updater.update(context, f, said = { s -> updateWords.text = s }) { k ->
            updateRing.spinning = false
            updateRing.progress = k
            updateRing.invalidate()
            updateButton.text = if (k >= 1f) "Installing…" else "Downloading ${(k * 100).toInt()}%"
        }
    }

    // ---- Help ----

    private fun help() {
        group(Ui.row(context, "Chime ${BuildInfo.version(context)}", "Made for one phone, in Bloom's, Vault's, Notes' and Crate's family. It asks only for its updates and the weather, which is told a place and nothing else"))
        gap()
        // What's done by holding, swiping or dragging, which nothing on the screen shows.
        list.addView(Ui.label(context, "Gestures"), Ui.lp(top = (6 * d).toInt(), bottom = (8 * d).toInt()))
        group(*Help.GESTURES.mapIndexed { i, (a, b) -> if (i == 0) keep("gestures", Ui.row(context, a, b)) else Ui.row(context, a, b) }.toTypedArray())
        gap()
        val crash = CrashLog.read(context)
        if (crash.isNotBlank()) {
            group(
                keep("crash", SettingsUi.link(context, "Copy the crash log", "What went wrong and where, nothing about your alarms. Paste it to Claude") {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Chime crash log", crash))
                    host.note("Copied")
                }),
                SettingsUi.link(context, "Clear it", null) { CrashLog.clear(context); build() },
            )
        } else group(keep("crash", Ui.row(context, "No crashes", "If Chime ever crashes, what went wrong shows here to copy")))
        gap()
        group(keep("smooth", Ui.row(context, "Show smoothness", "A small meter at the top: how many frames were slow in the last 5 seconds",
            Toggle(context, prefs.showSmoothness) { v -> Smoothness.set(host, v) })))
    }

}
