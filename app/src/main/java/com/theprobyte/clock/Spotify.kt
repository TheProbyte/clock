package com.theprobyte.clock

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Spotify songs (or albums, playlists) as an alarm's or a timer's sound. Chime keeps only the link you
 * paste and hands it to the Spotify app when it rings: Chime sends nothing anywhere and asks Spotify for
 * nothing over the internet. Spotify plays on the media volume, so that's raised to at least half while it
 * rings (and rises gently, as the alarm volume does) and put back after. If Spotify isn't playing within
 * 10 seconds (not installed, signed out, offline, or Android kept it from opening), the phone's alarm
 * sound rings instead: an alarm is never left silent.
 */
object Spotify {
    const val PACKAGE = "com.spotify.music"
    private val KINDS = "track|album|playlist|artist|episode|show"

    /** Spotify's address in [text] as Chime keeps it ("spotify:track:…", or a spotify.link short link), or null. */
    fun parse(text: String): String? {
        val t = text.trim()
        Regex("spotify:($KINDS):([A-Za-z0-9]{10,})").find(t)?.let { return "spotify:${it.groupValues[1]}:${it.groupValues[2]}" }
        Regex("https?://open\\.spotify\\.com/(?:intl-[A-Za-z-]+/)?(?:embed/)?($KINDS)/([A-Za-z0-9]{10,})").find(t)
            ?.let { return "spotify:${it.groupValues[1]}:${it.groupValues[2]}" }
        Regex("https?://spotify\\.(?:link|app\\.link)/[A-Za-z0-9_-]+").find(t)?.let { return it.value.replaceFirst("http://", "https://") }
        return null
    }

    fun isSpotify(sound: String) = sound.startsWith("spotify:") || sound.startsWith("https://spotify.")

    /** "A Spotify song", "A Spotify playlist"… from what's kept. */
    fun kindWords(sound: String): String = when (sound.removePrefix("spotify:").substringBefore(':')) {
        "track" -> "A Spotify song"
        "album" -> "A Spotify album"
        "playlist" -> "A Spotify playlist"
        "artist" -> "A Spotify artist"
        "episode", "show" -> "A Spotify podcast"
        else -> "Something on Spotify"
    }

    fun installed(ctx: Context): Boolean = try { ctx.packageManager.getPackageInfo(PACKAGE, 0); true } catch (e: Exception) { false }

    /** Asks Spotify to open (and play) [sound]. False if Android said no at once. */
    fun open(ctx: Context, sound: String): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sound)).setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        true
    } catch (e: Exception) { false }

    /** A play (or pause) press, as headphones send it, to whatever plays music (Spotify, once it's up). */
    fun press(ctx: Context, code: Int) {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val t = SystemClock.uptimeMillis()
        try {
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
        } catch (e: Exception) { }
    }

    fun playing(ctx: Context): Boolean = try { ctx.getSystemService(AudioManager::class.java)?.isMusicActive == true } catch (e: Exception) { false }

    /** What's ringing with Spotify now: the ringing screen opens it too (Android lets a screen open apps when a service can't). */
    @Volatile var ringing: String? = null
}

/**
 * Picking a sound, for an alarm (the editor) or for timers (Settings): the phone's alarm sound, Chime's own,
 * a Spotify song, or one from the phone's sounds.
 */
object SoundPick {
    fun open(host: MainActivity, screen: Screen, anchor: View, current: String, forTimers: Boolean, pick: (String, String) -> Unit) {
        val rows = ArrayList<MenuPop.Row>()
        rows.add(MenuPop.Row("The phone's alarm sound", Glyphs.G.BELL, on = current.isEmpty()) { pick("", "") })
        for (m in Sounds.MADE) rows.add(MenuPop.Row(m.name, Glyphs.G.MUSIC, on = current == "made:${m.key}") { pick("made:${m.key}", m.name) })
        // Your named Spotify songs, each as one of the sounds; then a new one.
        val songs = ChimeApp.prefs(host).songs
        for ((i, song) in songs.withIndex()) rows.add(MenuPop.Row(song.second.ifEmpty { Spotify.kindWords(song.first) }, Glyphs.G.PLAY,
            on = current == song.first, gap = i == 0, detail = "Spotify") { pick(song.first, song.second.ifEmpty { Spotify.kindWords(song.first) }) })
        rows.add(MenuPop.Row(if (songs.isEmpty()) "A Spotify song…" else "Another Spotify song…", Glyphs.G.PLUS,
            on = Spotify.isSpotify(current) && songs.none { it.first == current }, gap = songs.isEmpty()) { spotify(host, screen, "", pick = pick) })
        rows.add(MenuPop.Row("From the phone's sounds…", Glyphs.G.MORE) { phone(host, current, forTimers, pick) })
        MenuPop(host, anchor, rows, host::note, beside = true).open(screen)
    }

    private fun phone(host: MainActivity, current: String, forTimers: Boolean, pick: (String, String) -> Unit) {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE or RingtoneManager.TYPE_NOTIFICATION)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, if (forTimers) "Timers' sound" else "Alarm sound")
        if (current.startsWith("content:")) i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
        host.launchForData(i) { data ->
            @Suppress("DEPRECATION")
            val uri = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) ?: return@launchForData
            if (uri == android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI || uri == android.provider.Settings.System.DEFAULT_RINGTONE_URI) { pick("", ""); return@launchForData }
            val title = try { RingtoneManager.getRingtone(host, uri)?.getTitle(host) } catch (e: Exception) { null } ?: "A sound from the phone"
            pick(uri.toString(), title)
        }
    }

    /**
     * A Spotify song, by its link: in Spotify, Share › Copy link, then paste it here (a link already copied
     * is put in for you), and give it a name. It's kept with your songs, so any alarm (or the timers) can
     * pick it by name; Try it opens it in Spotify now, so you can hear that it plays. With [named], the song
     * kept under that name is being changed ([forget]: Forget it, offered then).
     */
    fun spotify(host: MainActivity, screen: Screen, current: String, named: String = "", forget: (() -> Unit)? = null, pick: (String, String) -> Unit) {
        val ctx: Context = host
        val d = ctx.resources.displayMetrics.density
        val s = Sheet(ctx)
        s.body.addView(Ui.title(ctx, if (named.isNotEmpty()) named else "A Spotify song", 24f), Ui.lp(bottom = (6 * d).toInt()))
        val there = Spotify.installed(ctx)
        s.body.addView(Ui.text(ctx, if (there) "In Spotify, open the song (or an album or playlist), tap Share, then Copy link, and paste it here."
            else "Spotify isn't on this phone. Install it and sign in, then come back.", 14f, Fonts.body, Retro.DIM), Ui.lp(bottom = (12 * d).toInt()))
        val link = Ui.input(ctx, "Paste the link")
        link.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        if (Spotify.isSpotify(current)) link.setText(current)
        else clip(ctx)?.let { link.setText(it) }
        val said = Ui.text(ctx, "", 13f, Fonts.bodyMedium, Retro.DIM)
        val name = Ui.input(ctx, "Its name, as the sound list will show it")
        name.setText(named)
        name.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        name.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        val use = Ui.button(ctx, "Use it", filled = true) { }
        fun check() {
            val got = Spotify.parse(link.text.toString())
            said.text = when {
                link.text.isBlank() -> ""
                got == null -> "That isn't a Spotify link"
                else -> Spotify.kindWords(got) + ", ready"
            }
            said.setTextColor(if (got == null) Retro.BRICK else Retro.TEAL)
            use.alpha = if (got != null) 1f else 0.4f
        }
        link.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = check()
        })
        link.setOnEditorActionListener { _, _, _ -> host.hideKeyboard(); true }
        s.body.addView(Ui.pill(ctx, null, link), Ui.lp(bottom = (4 * d).toInt()))
        s.body.addView(said.apply { setPadding((6 * d).toInt(), 0, 0, 0) }, Ui.lp(bottom = (10 * d).toInt()))
        s.body.addView(Ui.pill(ctx, null, name), Ui.lp(bottom = (12 * d).toInt()))
        val row = Ui.hbox(ctx)
        row.addView(Ui.button(ctx, "Paste") {
            val c = clip(ctx, any = true)
            if (c == null) host.note("Nothing copied yet") else link.setText(c)
        }, LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f))
        row.addView(Ui.button(ctx, "Try in Spotify", glyph = Glyphs.G.PLAY) {
            val got = Spotify.parse(link.text.toString())
            if (!there) { host.note("Spotify isn't installed"); return@button }
            if (got == null) {
                host.packageManager.getLaunchIntentForPackage(Spotify.PACKAGE)?.let { host.startActivity(it) }
                return@button
            }
            tryIt(host, got)
        }, LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f).apply { leftMargin = (10 * d).toInt() })
        s.body.addView(row, Ui.lp(bottom = (10 * d).toInt()))
        s.body.addView(Ui.text(ctx, "Kept with your songs, to pick for any alarm. If Spotify isn't playing within 10 seconds when it rings, the phone's alarm sound rings instead.", 12.5f, Fonts.body, Retro.DIM),
            Ui.lp(bottom = (12 * d).toInt()))
        use.setOnClickListener {
            val got = Spotify.parse(link.text.toString())
            if (got == null) { Ui.shake(link); Buzz.buzz(it, Buzz.Kind.REJECT); return@setOnClickListener }
            Buzz.buzz(it, Buzz.Kind.CONFIRM)
            host.hideKeyboard()
            val called = name.text.toString().trim()
            if (current.isNotEmpty() && current != got) ChimeApp.prefs(ctx).let { p -> p.songs = p.songs.filter { it.first != current } }
            ChimeApp.prefs(ctx).keepSong(got, called)
            pick(got, called.ifEmpty { Spotify.kindWords(got) })
            s.close()
        }
        use.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
        s.body.addView(use, LinearLayout.LayoutParams(Ui.MATCH, (56 * d).toInt()))
        if (forget != null) s.body.addView(Ui.link(ctx, "Forget this song", Retro.BRICK) { s.close(); forget() }.apply { gravity = android.view.Gravity.CENTER },
            Ui.lp(top = (12 * d).toInt()))
        check()
        screen.addView(s, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        s.open()
    }

    /** Opens it in Spotify now; back in Chime, the pill says whether it was playing. */
    private fun tryIt(host: MainActivity, sound: String) {
        if (!Spotify.open(host, sound)) { host.note("Spotify wouldn't open"); return }
        val main = Handler(Looper.getMainLooper())
        main.postDelayed({ if (!Spotify.playing(host)) Spotify.press(host, KeyEvent.KEYCODE_MEDIA_PLAY) }, 4000)
        main.postDelayed({
            host.note(if (Spotify.playing(host)) "Spotify is playing it: it'll ring like that" else "Spotify didn't start it by itself: the phone's sound would ring instead")
        }, 10_000)
    }

    /** A Spotify link on the clipboard ([any]: or whatever's there), or null. */
    private fun clip(ctx: Context, any: Boolean = false): String? = try {
        val c = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
        val t = c?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
        if (t == null) null else if (Spotify.parse(t) != null) t else if (any) t else null
    } catch (e: Exception) { null }
}
