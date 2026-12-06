package com.theprobyte.clock

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings

/**
 * Settings › Ringing for sure: what Android has to allow so an alarm can't be missed, each with a kind
 * word and the way to allow it. Home shows a card while any is missing.
 */
object Sure {
    class Check(val key: String, val title: String, val ok: Boolean, val okWords: String, val why: String, val fix: (MainActivity, () -> Unit) -> Unit)

    fun checks(ctx: Context): List<Check> {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val notes = nm?.areNotificationsEnabled() == true
        val full = Build.VERSION.SDK_INT < 34 || nm?.canUseFullScreenIntent() == true
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val battery = am?.isBackgroundRestricted != true
        val handler = ctx.packageManager.resolveActivity(Intent(AlarmClock.ACTION_SET_ALARM), 0)?.activityInfo?.packageName
        val ours = handler == ctx.packageName
        return listOf(
            Check("notify", "Notifications", notes, "Allowed: the ringing screen can come up",
                "Without them the ringing screen can't come up, and nothing shows in the shade") { a, done ->
                a.ask(android.Manifest.permission.POST_NOTIFICATIONS) { ok ->
                    if (!ok) a.launchForResult(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)) { done() }
                    else done()
                }
            },
            Check("full", "Ringing screen over the lock screen", full, "Allowed",
                "So a ringing alarm fills the screen, even when the phone is locked") { a, done ->
                a.launchForResult(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${a.packageName}"))) { done() }
            },
            Check("battery", "Battery", battery, "Not held back",
                "Battery saving is holding Chime back. Alarms still ring, but timers' notifications may lag") { a, done ->
                a.launchForResult(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}"))) { done() }
            },
            Check("app", "Default clock app", ours, "Other apps' alarms and timers come to Chime",
                if (handler == null || handler == "android") "When Android asks which clock app, pick Chime and Always"
                else "Another clock app answers now. In its App info, Open by default, clear its defaults") { a, done ->
                // Android asks which app (pick Chime, Always); or another app is set: its App info, to clear that.
                if (handler == null || handler == "android") a.launchForResult(Intent(AlarmClock.ACTION_SHOW_ALARMS)) { done() }
                else a.launchForResult(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$handler"))) { done() }
            },
        )
    }

    /** Only what stops an alarm from ringing on screen counts here (the clock-app choice doesn't). */
    fun allGood(ctx: Context) = checks(ctx).filter { it.key == "notify" || it.key == "full" }.all { it.ok }
}
