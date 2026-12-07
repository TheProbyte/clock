package com.theprobyte.clock

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle

/**
 * Kite (the sibling browser) may read one thing: the weather outside now, as a sky (`weather`: its kind, day or night,
 * the temperature and when Chime fetched it), for its new tab page's sky. Only Kite signed with Chime's own key is
 * answered, and nothing goes anywhere: Kite asks nothing of the internet for it.
 *
 * What Pane (the home screen) sees of Chime's timers: each one's end, so Pane can draw a ring draining round its
 * dot, and a few things Pane may do (start one from its search, pause or go on, cancel). Only Pane is answered:
 * Android tells a provider who is asking. Pane is told the moment anything changes.
 */
class PaneTimerProvider : ContentProvider() {
    override fun onCreate() = true

    private fun fromPane(): Boolean = callingPackage == PANE

    private fun fromKite(): Boolean {
        val ctx = context ?: return false
        val who = callingPackage ?: return false
        return who == KITE && try {
            ctx.packageManager.checkSignatures(who, ctx.packageName) == android.content.pm.PackageManager.SIGNATURE_MATCH
        } catch (e: Exception) { false }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        if (uri.lastPathSegment == "weather") return weather()
        if (!fromPane()) return null
        val ctx = context ?: return null
        val c = MatrixCursor(arrayOf("id", "label", "total", "ends_wall", "left", "running", "ringing"))
        for (t in Store.timers(ctx)) {
            c.addRow(arrayOf<Any>(t.id, t.label, t.total, t.endsWall, t.remaining(Timers.now()), if (t.running) 1 else 0, if (t.ringing) 1 else 0))
        }
        return c
    }

    /** Now's sky, from the hour of Chime's kept forecast nearest now (it reaches 48 hours on); nothing if it's older. */
    private fun weather(): Cursor? {
        if (!fromKite()) return null
        val ctx = context ?: return null
        val c = MatrixCursor(arrayOf("sky", "day", "temp", "got"))
        val f = Weather.forecast(ctx) ?: return c
        val now = System.currentTimeMillis()
        val h = Weather.hourAt(f, now)
        when {
            h != null -> c.addRow(arrayOf<Any>(Weather.sky(h.code).name, if (h.day) 1 else 0, h.temp, f.got))
            now - f.got < 90 * 60_000L -> c.addRow(arrayOf<Any>(Weather.sky(f.now.code).name, if (f.now.day) 1 else 0, f.now.temp, f.got))
        }
        return c
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!fromPane()) return null
        val ctx = context ?: return null
        when (method) {
            "start" -> {
                val s = arg?.toIntOrNull() ?: return null
                if (s in 1..(24 * 3600)) Timers.start(ctx, s, extras?.getString("label").orEmpty())
            }
            "toggle" -> arg?.toLongOrNull()?.let { Timers.toggle(ctx, it) }
            "cancel" -> arg?.toLongOrNull()?.let { id ->
                if (Store.timer(ctx, id)?.ringing == true || Ringing.timers.any { it.timerId == id }) Timers.reset(ctx, id) else Timers.remove(ctx, id)
            }
            else -> return null
        }
        return Bundle()
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    companion object {
        const val PANE = "tv.latentdiffusion.launcher"
        const val KITE = "com.theprobyte.browser"
        val URI: Uri = Uri.parse("content://com.theprobyte.clock.pane/timers")

        /** Tells Pane something changed (it reads again). */
        fun changed(ctx: Context) {
            try { ctx.contentResolver.notifyChange(URI, null) } catch (e: Exception) { }
        }
    }
}
