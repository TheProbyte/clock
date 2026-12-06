package com.theprobyte.clock

import android.annotation.SuppressLint
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The world clock: your cities, each with its time, how far ahead or behind it is, and whether it's day
 * (a sun), dusk or dawn, or night (a moon) there. Hold one to move it or take it away; + adds one.
 */
class WorldRoom(home: HomeScreen) : Room(home) {
    override val title = "World clock"
    override val plusSaid = "Add a city"

    override fun aside(): String {
        val zone = ZoneId.systemDefault()
        val here = zone.id.substringAfterLast('/').replace('_', ' ')
        return "$here " + Words.clock(ctx, System.currentTimeMillis())
    }

    override fun plus(v: View) = host.push(CityScreen(host))

    override fun build(into: LinearLayout) {
        val ids = ChimeApp.prefs(ctx).cities
        val cities = ids.mapNotNull { Cities.byId(it) }
        if (cities.isEmpty()) {
            val mark = EmptyMark(ctx).apply { glyph = Glyphs.G.GLOBE }
            into.addView(mark, Ui.lp(top = (12 * d).toInt()))
            into.addView(Ui.text(ctx, "No cities yet", 17f, Fonts.bodyMedium, Retro.INK).apply { gravity = Gravity.CENTER }, Ui.lp(top = (8 * d).toInt()))
            into.addView(Ui.text(ctx, "Tap + to add one", 14f, Fonts.body, Retro.DIM).apply { gravity = Gravity.CENTER }, Ui.lp(top = (2 * d).toInt(), bottom = (10 * d).toInt()))
            mark.breathe()
            return
        }
        for ((i, c) in cities.withIndex()) into.addView(card(c, i, cities.size), Ui.lp(bottom = (10 * d).toInt()))
    }

    private fun card(c: Cities.City, index: Int, count: Int): View {
        val now = System.currentTimeMillis()
        val here = ZoneId.systemDefault()
        val there = ZoneId.of(c.zone)
        val light = Cities.light(c, now)
        val r = Ui.hbox(ctx)
        r.gravity = Gravity.CENTER_VERTICAL
        val tint = when (light) { Cities.Light.DAY -> Retro.MUSTARD; Cities.Light.DUSK -> Retro.ORANGE; Cities.Light.NIGHT -> Retro.TEAL }
        r.background = Glass(22 * d, d).apply { glow = Retro.withAlpha(tint, 0.6f); glowX = 34 * d; glowY = 38 * d }
        r.setPadding((14 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        r.addView(GlyphView(ctx, if (light == Cities.Light.NIGHT) Glyphs.G.MOON else Glyphs.G.SUN, tint),
            LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()).apply { rightMargin = (12 * d).toInt() })
        val col = Ui.vbox(ctx)
        col.addView(Ui.text(ctx, c.name, 16f, Fonts.bodyMedium, Retro.INK).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        val dayGap = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(here).toLocalDate(), Instant.ofEpochMilli(now).atZone(there).toLocalDate())
        val day = when (dayGap) { 1L -> " · tomorrow"; -1L -> " · yesterday"; else -> "" }
        col.addView(Ui.text(ctx, Cities.apart(now, there, here) + day, 13f, Fonts.body, Retro.DIM).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END },
            Ui.lp(top = (1 * d).toInt()))
        r.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val t = Instant.ofEpochMilli(now).atZone(there)
        val h24 = Words.h24(ctx)
        r.addView(Ui.text(ctx, Words.hm(t.hour, t.minute, h24, suffix = false), 30f, Fonts.display, Retro.INK).apply { fontFeatureSettings = "tnum" })
        if (!h24) r.addView(Ui.text(ctx, Words.ampm(t.hour), 12f, Fonts.bodyMedium, Retro.DIM), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).apply { leftMargin = (4 * d).toInt() })
        r.contentDescription = "${c.name}, ${Words.hm(t.hour, t.minute, h24)}, ${Cities.apart(now, there, here)}$day, " +
            when (light) { Cities.Light.DAY -> "day"; Cities.Light.DUSK -> "dusk"; Cities.Light.NIGHT -> "night" }
        r.isClickable = true
        Hold.attach(r) { _, _ -> menu(r, c, index, count) }
        return r
    }

    private fun menu(anchor: View, c: Cities.City, i: Int, count: Int): Held {
        val prefs = ChimeApp.prefs(ctx)
        fun move(by: Int) {
            val l = prefs.cities.toMutableList()
            val at = l.indexOf(c.id)
            if (at < 0 || at + by !in l.indices) return
            l.removeAt(at); l.add(at + by, c.id)
            prefs.cities = l
            home.refresh()
        }
        val rows = ArrayList<MenuPop.Row>()
        if (i > 0) rows.add(MenuPop.Row("Move up", Glyphs.G.UNDO) { move(-1) })
        if (i < count - 1) rows.add(MenuPop.Row("Move down", Glyphs.G.DOWNLOAD) { move(1) })
        rows.add(MenuPop.Row("Take away", Glyphs.G.CLOSE, Retro.BRICK, gap = true) {
            val before = prefs.cities
            prefs.cities = before.filter { it != c.id }
            home.refresh()
            host.undo.show("${c.name} taken away") { prefs.cities = before; home.refresh() }
        })
        return MenuPop(ctx, anchor, rows, host::note, beside = true).also { it.open(home) }
    }
}

/** Adding a city: every bundled city, found by typing in the dock (name, country or zone). */
@SuppressLint("ViewConstructor")
class CityScreen(host: MainActivity) : Screen(host) {
    private val d = resources.displayMetrics.density
    private val page = Page(context, bottomAlign = true)
    private val list = Ui.vbox(context)
    private val search = Ui.input(context, "Find a city")

    init {
        page.content.setPadding((14 * d).toInt(), (28 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        page.content.addView(Ui.title(context, "Add a city", 30f), Ui.lp(bottom = (14 * d).toInt()))
        page.content.addView(list, Ui.lp())
        val bar = Ui.hbox(context)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(RoundButton(context, Glyphs.G.BACK) { host.hideKeyboard(); host.pop() }.apply { contentDescription = "Back" })
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = build()
        })
        search.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        val pill = Ui.pill(context, null, search)
        pill.addView(GlyphTap(context, Glyphs.G.SEARCH, Retro.DIM) { host.showKeyboard(search) }, 0,
            LinearLayout.LayoutParams((26 * d).toInt(), (40 * d).toInt()).apply { rightMargin = (6 * d).toInt() })
        pill.minimumHeight = (52 * d).toInt()
        bar.addView(pill, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = (10 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))
        build()
    }

    /** Types into search, as you would (for screenshots). */
    fun demoSearch(q: String) = search.setText(q)

    override fun onBack(): Boolean {
        if (search.text.isNotEmpty()) { search.setText(""); host.hideKeyboard(); return true }
        return false
    }

    private fun build() {
        list.removeAllViews()
        val q = search.text.toString().trim()
        val mine = ChimeApp.prefs(context).cities.toSet()
        val found = Cities.find(q).filter { it.id !in mine }
        if (found.isEmpty()) {
            list.addView(Ui.text(context, "No city called “$q” here. Try the country, or a nearby city", 15f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
            return
        }
        val now = System.currentTimeMillis()
        val h24 = Words.h24(context)
        // Nearest the thumb: the best match last, so it sits just above the dock.
        val rows = found.take(80).reversed().map { c ->
            val t = Instant.ofEpochMilli(now).atZone(ZoneId.of(c.zone))
            Ui.row(context, c.name, c.country + " · " + Words.hm(t.hour, t.minute, h24), Ui.text(context, "+", 22f, Fonts.body, Retro.DIM)) {
                val prefs = ChimeApp.prefs(context)
                prefs.cities = prefs.cities + c.id
                host.hideKeyboard()
                host.pop()
                host.home()?.let { h -> h.go(3, animate = false); h.refresh() }
                host.note("${c.name} added")
            }
        }
        list.addView(SettingsUi.group(context, rows), Ui.lp(bottom = (8 * d).toInt()))
        page.scroll.post { page.scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
