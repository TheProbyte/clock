package com.theprobyte.clock

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Chime's own sounds, made on the phone (no files): a few soft bell and wood tones, each a short loop
 * worked out as numbers ([pcm], plain Kotlin and tested). They play from memory, so they work before the
 * phone is unlocked and can't go missing.
 */
object Sounds {
    class Made(val key: String, val name: String)

    val MADE = listOf(
        Made("chime", "Chime"),
        Made("dawn", "Dawn"),
        Made("marimba", "Marimba"),
        Made("beeps", "Beeps"),
    )

    const val RATE = 44100

    fun made(key: String): Made? = MADE.firstOrNull { it.key == key }

    /** What an alarm's sound is called: Chime's own by name, the phone's default, or the picker's name. */
    fun nameOf(sound: String, picked: String): String = when {
        sound.isEmpty() -> "The phone's alarm sound"
        sound.startsWith("made:") -> made(sound.removePrefix("made:"))?.name ?: "Chime"
        Spotify.isSpotify(sound) -> picked.ifEmpty { Spotify.kindWords(sound) }
        picked.isNotEmpty() -> picked
        else -> "A sound on the phone"
    }

    /** One loop of [key], 16-bit mono at [RATE]. */
    fun pcm(key: String): ShortArray {
        val out = FloatArray(RATE * 3)
        fun bell(at: Double, f: Double, amp: Double, decay: Double, partials: DoubleArray = doubleArrayOf(1.0, 2.76, 5.4), weights: DoubleArray = doubleArrayOf(1.0, 0.35, 0.12)) {
            val start = (at * RATE).toInt()
            for (i in start until out.size) {
                val t = (i - start).toDouble() / RATE
                val env = exp(-t * decay) * (1 - exp(-t * 400))
                if (t > 0.05 && env < 0.0005) break
                var s = 0.0
                for (k in partials.indices) s += weights[k] * sin(2 * PI * f * partials[k] * t) * exp(-t * decay * k * 0.6)
                out[i] += (amp * env * s).toFloat()
            }
        }
        when (key) {
            // Two soft bells, a fifth apart, and a pause.
            "dawn" -> { bell(0.0, 392.0, 0.3, 1.6); bell(0.45, 523.25, 0.28, 1.6); bell(0.9, 659.25, 0.26, 1.4); bell(1.35, 784.0, 0.22, 1.2) }
            // Hollow wood: quick notes up and back.
            "marimba" -> {
                val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.5, 783.99, 659.25)
                for ((i, f) in notes.withIndex()) bell(i * 0.18, f, 0.32, 7.0, doubleArrayOf(1.0, 4.0, 10.0), doubleArrayOf(1.0, 0.25, 0.05))
            }
            // Plain beeps, the way kitchen timers sound.
            "beeps" -> for (k in 0 until 4) {
                val start = (k * 0.25 * RATE).toInt()
                for (i in 0 until (0.12 * RATE).toInt()) {
                    val t = i.toDouble() / RATE
                    val env = minOf(1.0, t * 200, (0.12 - t) * 200)
                    out[start + i] += (0.28 * env * sin(2 * PI * 1760 * t)).toFloat()
                }
            }
            // Chime: three bells falling, the house sound.
            else -> { bell(0.0, 880.0, 0.3, 2.2); bell(0.3, 659.25, 0.3, 2.2); bell(0.6, 523.25, 0.32, 1.8) }
        }
        return ShortArray(out.size) { (out[it].coerceIn(-1f, 1f) * 32000f).toInt().toShort() }
    }

    /** How loud a gentle alarm is, [t] seconds into a rise of [rise] seconds: from about -40 dB to full, evenly to the ear. */
    fun riseVolume(t: Float, rise: Int): Float {
        if (rise <= 0) return 1f
        val k = (t / rise).coerceIn(0f, 1f)
        return 10.0.pow(-2.0 * (1 - k)).toFloat()
    }
}

/**
 * Plays an alarm's sound on the alarm stream (USAGE_ALARM, so Do Not Disturb lets it through), looping and
 * rising gently. If the chosen sound can't play, the phone's own alarm sound plays; if that can't either,
 * Chime's own chime (made in memory); [onSilent] hears if nothing at all could play, so vibration carries it.
 */
class Ringer(private val ctx: Context, private val onSilent: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var track: AudioTrack? = null
    private var startedAt = 0L
    private var rise = 0
    private var stopped = false
    private var raisedFrom = -1
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    /** What actually played: "chosen", "default", "made" or "none" (for the debug log and tests on the phone). */
    var playing = "none"
        private set

    fun start(sound: String, riseSec: Int) {
        stopped = false
        rise = riseSec
        startedAt = System.nanoTime()
        louder()
        when {
            sound.startsWith("made:") -> if (!made(sound.removePrefix("made:"))) fallback(0)
            sound.isEmpty() -> fallback(0)
            Spotify.isSpotify(sound) -> spotify(sound)
            else -> play(Uri.parse(sound), "chosen") { fallback(0) }
        }
        main.post(ramp)
    }

    /** 0: the phone's alarm sound; 1: Chime's own; then nothing. */
    private fun fallback(step: Int) {
        if (stopped) return
        when (step) {
            0 -> play(Settings.System.DEFAULT_ALARM_ALERT_URI, "default") { fallback(1) }
            1 -> if (!made("chime")) fallback(2)
            else -> { playing = "none"; onSilent() }
        }
    }

    private fun play(uri: Uri, what: String, failed: () -> Unit) {
        releasePlayer()
        val mp = MediaPlayer()
        var settled = false
        val giveUp = Runnable { if (!settled) { settled = true; releasePlayer(); failed() } }
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(ctx, uri)
            mp.isLooping = true
            mp.setVolume(volume(), volume())
            mp.setOnPreparedListener { if (!settled && !stopped) { settled = true; main.removeCallbacks(giveUp); it.start(); playing = what } }
            mp.setOnErrorListener { _, _, _ -> main.removeCallbacks(giveUp); if (!stopped) { settled = true; releasePlayer(); failed() }; true }
            player = mp
            mp.prepareAsync()
            // A sound that never gets ready (a file on a card that's gone) is given up on after 4 seconds.
            main.postDelayed(giveUp, 4000)
        } catch (e: Exception) {
            settled = true
            releasePlayer()
            failed()
        }
    }

    private fun made(key: String): Boolean = try {
        releaseTrack()
        val pcm = Sounds.pcm(key)
        val t = AudioTrack.Builder().setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Sounds.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
        t.write(pcm, 0, pcm.size)
        t.setLoopPoints(0, pcm.size, -1)
        t.setVolume(volume())
        t.play()
        track = t
        playing = "made"
        true
    } catch (e: Exception) { releaseTrack(); false }

    private fun volume() = Sounds.riseVolume((System.nanoTime() - startedAt) / 1e9f, rise)

    // ---- Spotify ----

    private var spotifyOn = false
    private var musicFrom = -1
    private var musicTo = 0

    /**
     * Hands the song to Spotify (the ringing screen asks too, as Android may only let a screen open it),
     * with the media volume up to at least half, or full when always loud (from a fifth of that, rising, for a gentle alarm). A play
     * press after 4 seconds if it's quiet; after 10, still quiet, the phone's alarm sound rings instead.
     */
    private fun spotify(sound: String) {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (!Spotify.installed(ctx) || am == null) { fallback(0); return }
        try {
            musicFrom = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            musicTo = if (ChimeApp.prefs(ctx).loud) max else maxOf(musicFrom, (max + 1) / 2)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, if (rise > 0) maxOf(1, musicTo / 5) else musicTo, 0)
        } catch (e: Exception) { musicFrom = -1 }
        spotifyOn = true
        playing = "spotify"
        Spotify.ringing = sound
        Spotify.open(ctx, sound)
        main.postDelayed(nudge, 4000)
        main.postDelayed(check, 10_000)
    }

    private val nudge = Runnable { if (!stopped && spotifyOn && !Spotify.playing(ctx)) Spotify.press(ctx, android.view.KeyEvent.KEYCODE_MEDIA_PLAY) }

    private val check = Runnable {
        if (stopped || !spotifyOn || Spotify.playing(ctx)) return@Runnable
        // Spotify didn't start: never a silent alarm.
        spotifyOff(pause = false)
        fallback(0)
    }

    private fun spotifyOff(pause: Boolean) {
        if (!spotifyOn) return
        spotifyOn = false
        Spotify.ringing = null
        main.removeCallbacks(nudge)
        main.removeCallbacks(check)
        if (pause && Spotify.playing(ctx)) Spotify.press(ctx, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
        if (musicFrom >= 0) {
            try { ctx.getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_MUSIC, musicFrom, 0) } catch (e: Exception) { }
            musicFrom = -1
        }
    }

    private fun spotifyRamp() {
        if (!spotifyOn || rise <= 0 || musicFrom < 0) return
        val k = (((System.nanoTime() - startedAt) / 1e9f) / rise).coerceIn(0f, 1f)
        val want = maxOf(1, Math.round(musicTo * (0.2f + 0.8f * k)))
        try {
            val am = ctx.getSystemService(AudioManager::class.java) ?: return
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) < want) am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0)
        } catch (e: Exception) { }
    }

    private val ramp = object : Runnable {
        override fun run() {
            if (stopped) return
            val v = volume()
            try { player?.setVolume(v, v) } catch (e: Exception) { }
            try { track?.setVolume(v) } catch (e: Exception) { }
            spotifyRamp()
            if (v < 1f) main.postDelayed(this, 200)
        }
    }

    /**
     * Always loud (Settings › Ringing, on unless turned off): the alarm volume goes to its loudest while ringing.
     * Otherwise an alarm volume turned right down would ring silently, so it's raised to half. Either way it's put back after.
     */
    private fun louder() {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        try {
            val now = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val want = if (ChimeApp.prefs(ctx).loud) max else if (now == 0) (max + 1) / 2 else now
            if (want > now) {
                raisedFrom = now
                am.setStreamVolume(AudioManager.STREAM_ALARM, want, 0)
            }
        } catch (e: Exception) { raisedFrom = -1 }
    }

    private fun releasePlayer() { try { player?.release() } catch (e: Exception) { }; player = null }
    private fun releaseTrack() { try { track?.stop() } catch (e: Exception) { }; try { track?.release() } catch (e: Exception) { }; track = null }

    fun stop() {
        stopped = true
        main.removeCallbacks(ramp)
        spotifyOff(pause = true)
        releasePlayer()
        releaseTrack()
        playing = "none"
        if (raisedFrom >= 0) {
            try { ctx.getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_ALARM, raisedFrom, 0) } catch (e: Exception) { }
            raisedFrom = -1
        }
    }
}
