package com.theprobyte.clock

import android.annotation.SuppressLint
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import java.time.ZoneId

/**
 * An alarm, new or changed, rising from the bottom: the time dial at the top (thumb-sized, with when
 * it would ring under the time), then the days, its name, sound, snooze, gentle rise and vibration.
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
    private val daysWords = Ui.text(context, "", 13f, Fonts.body, Retro.DIM)
    private val name = Ui.input(context, "Name (wake up, pills…)")
    private val soundRow: LinearLayout
    private val save: LensButton

    override val way get() = Way.RISE

    init {
        val c = page.content
        c.setPadding((16 * d).toInt(), (20 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
        c.addView(Ui.title(context, if (was == null) "New alarm" else "Alarm", 28f), Ui.lp(bottom = (6 * d).toInt()))
        dial = TimeDial(context, a.hour, a.minute) { h, m -> a.hour = h; a.minute = m; told() }
        c.addView(dial, Ui.lp(bottom = (10 * d).toInt()))

        c.addView(Ui.label(context, "Repeats"), Ui.lp(top = (6 * d).toInt()))
        c.addView(DaysRow(context, a.days) { days -> a.days = days; told() }, Ui.lp(top = (6 * d).toInt()))
        c.addView(daysWords, Ui.lp(top = (2 * d).toInt(), bottom = (14 * d).toInt()))
        daysWords.gravity = Gravity.CENTER

        name.setText(a.name)
        name.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        name.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        name.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, b: Int, cn: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, cn: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { a.name = s?.toString()?.trim().orEmpty() }
        })
        c.addView(Ui.pill(context, null, name), Ui.lp(bottom = (12 * d).toInt()))

        soundRow = SettingsUi.link(context, "Sound", Sounds.nameOf(a.sound, a.soundName)) { pickSound(it) }
        val snoozeNow = ChimeApp.prefs(context).snooze
        val snoozes = listOf(0, 5, 10, 15, 20, 30)
        val rows = listOf<View>(
            soundRow,
            Ui.row(context, "Gentle rise", ChimeApp.prefs(context).rise.let { r -> if (r <= 0) "Off in Settings: it starts loud" else "Starts quietly, full after $r s" },
                Toggle(context, a.gentle) { a.gentle = it }),
            Ui.row(context, "Vibration", "With the sound", Toggle(context, a.vibrate) { a.vibrate = it }),
            Ui.pillsRow(context, "Snooze", snoozes.map { if (it == 0) "As Settings ($snoozeNow)" else "$it min" }, snoozes.indexOf(a.snooze).coerceAtLeast(0)) { i ->
                a.snooze = snoozes[i]
            },
        )
        c.addView(SettingsUi.group(context, rows), Ui.lp(bottom = (8 * d).toInt()))

        val bar = Ui.hbox(context)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.addView(RoundButton(context, Glyphs.G.BACK) { leave() }.apply { contentDescription = "Back" })
        if (was != null) {
            bar.addView(HoldRound(context, Glyphs.G.TRASH, Retro.BRICK, 600L, { host.note("Hold to delete") }) { delete() },
                LinearLayout.LayoutParams((52 * d).toInt(), (52 * d).toInt()).apply { leftMargin = (10 * d).toInt() })
        }
        save = Ui.button(context, "Save", filled = true) { Buzz.buzz(it, Buzz.Kind.CONFIRM); keep() }
        save.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
        bar.addView(save, LinearLayout.LayoutParams(0, (56 * d).toInt(), 1f).apply { leftMargin = (10 * d).toInt() })
        page.dock.addView(bar, Ui.lp())
        addView(page, LayoutParams(Ui.MATCH, Ui.MATCH))
        told()
    }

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

    /** The sound: the phone's alarm sound, Chime's own (made on the phone), or one picked from the phone's sounds. */
    private fun pickSound(anchor: View) {
        val rows = ArrayList<MenuPop.Row>()
        rows.add(MenuPop.Row("The phone's alarm sound", Glyphs.G.BELL, on = a.sound.isEmpty()) { setSound("", "") })
        for (m in Sounds.MADE) rows.add(MenuPop.Row(m.name, Glyphs.G.MUSIC, on = a.sound == "made:${m.key}") { setSound("made:${m.key}", m.name) })
        rows.add(MenuPop.Row("From the phone's sounds…", Glyphs.G.MORE, gap = true) { phoneSounds() })
        MenuPop(context, anchor, rows, host::note, beside = true).open(this)
    }

    private fun setSound(sound: String, name: String) {
        a.sound = sound
        a.soundName = name
        (soundRow.getChildAt(0) as? LinearLayout)?.let { col -> (col.getChildAt(1) as? android.widget.TextView)?.text = Sounds.nameOf(sound, name) }
    }

    private fun phoneSounds() {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE or RingtoneManager.TYPE_NOTIFICATION)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarm sound")
        if (a.sound.startsWith("content:")) i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(a.sound))
        host.launchForData(i) { data ->
            @Suppress("DEPRECATION")
            val uri = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) ?: return@launchForData
            if (uri == android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI || uri == android.provider.Settings.System.DEFAULT_RINGTONE_URI) { setSound("", ""); return@launchForData }
            val title = try { RingtoneManager.getRingtone(context, uri)?.getTitle(context) } catch (e: Exception) { null } ?: "A sound from the phone"
            setSound(uri.toString(), title)
        }
    }
}
