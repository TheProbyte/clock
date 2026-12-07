package com.theprobyte.clock

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle

/**
 * What Pane (the home screen) sees of Chime's timers: each one's end, so Pane can draw a ring draining round its
 * dot, and a few things Pane may do (start one from its search, pause or go on, cancel). Only Pane is answered:
 * Android tells a provider who is asking. Pane is told the moment anything changes.
 */
class PaneTimerProvider : ContentProvider() {
    override fun onCreate() = true

    private fun fromPane(): Boolean = callingPackage == PANE

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        if (!fromPane()) return null
        val ctx = context ?: return null
        val c = MatrixCursor(arrayOf("id", "label", "total", "ends_wall", "left", "running", "ringing"))
        for (t in Store.timers(ctx)) {
            c.addRow(arrayOf<Any>(t.id, t.label, t.total, t.endsWall, t.remaining(Timers.now()), if (t.running) 1 else 0, if (t.ringing) 1 else 0))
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
        val URI: Uri = Uri.parse("content://com.theprobyte.clock.pane/timers")

        /** Tells Pane something changed (it reads again). */
        fun changed(ctx: Context) {
            try { ctx.contentResolver.notifyChange(URI, null) } catch (e: Exception) { }
        }
    }
}
