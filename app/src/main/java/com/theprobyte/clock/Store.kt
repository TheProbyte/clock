package com.theprobyte.clock

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * Your alarms, timers and the stopwatch: in memory, and on the phone's device-protected storage (so they're
 * there before the phone is first unlocked after a restart). Every change is written by one background
 * writer, in order, to a temp file renamed into place, so a file is never half written. Reading is tiny
 * and done on first use. Anything that changes calls [Book.all] (through [changed]).
 */
object Store {
    private var alarmList: MutableList<Alarm>? = null
    private var timerList: MutableList<Timer>? = null
    private var watch: Stopwatch? = null
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "chime-writer").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val listeners = ArrayList<() -> Unit>()
    /** What the demo shows (screenshots): kept in memory only, never written. */
    @Volatile var demo = false

    private fun file(ctx: Context, name: String) = File(Disk.dir(ctx), name)

    private fun read(ctx: Context, name: String): String? = try {
        file(ctx, name).takeIf { it.exists() }?.readText()
    } catch (e: Exception) { null }

    private fun write(ctx: Context, name: String, text: String) {
        if (demo) return
        val app = ctx.applicationContext
        writer.execute {
            try {
                val f = file(app, name)
                val tmp = File(f.parentFile, "$name.tmp")
                java.io.FileOutputStream(tmp).use { out -> out.write(text.toByteArray()); out.fd.sync() }
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            } catch (e: Exception) {
            }
        }
    }

    /** Waits until everything changed so far is on the disk (a receiver, before Android may end the process). */
    fun drain() {
        val l = CountDownLatch(1)
        writer.execute { l.countDown() }
        try { l.await(3, java.util.concurrent.TimeUnit.SECONDS) } catch (e: InterruptedException) { }
    }

    // ---- Alarms ----

    @Synchronized
    fun alarms(ctx: Context): List<Alarm> {
        val l = alarmList ?: Alarm.listFromJson(read(ctx, "alarms.json") ?: "[]").toMutableList().also { alarmList = it }
        return l.sortedWith(compareBy<Alarm>({ it.hour }, { it.minute }, { it.id }))
    }

    fun alarm(ctx: Context, id: Long): Alarm? = alarms(ctx).firstOrNull { it.id == id }

    /** Adds [a] or puts it in place of the one with its id. */
    @Synchronized
    fun put(ctx: Context, a: Alarm, why: String = "change") {
        alarms(ctx)
        val l = alarmList!!
        val i = l.indexOfFirst { it.id == a.id }
        if (i >= 0) l[i] = a else l.add(a)
        saveAlarms(ctx)
        changed(ctx, why)
    }

    @Synchronized
    fun remove(ctx: Context, id: Long): Alarm? {
        alarms(ctx)
        val l = alarmList!!
        val i = l.indexOfFirst { it.id == id }
        if (i < 0) return null
        val a = l.removeAt(i)
        saveAlarms(ctx)
        changed(ctx, "remove")
        return a
    }

    /** Changes several alarms quietly, then saves and books once. */
    @Synchronized
    fun edit(ctx: Context, why: String, change: (MutableList<Alarm>) -> Unit) {
        alarms(ctx)
        change(alarmList!!)
        saveAlarms(ctx)
        changed(ctx, why)
    }

    /** Changes alarms and saves them without booking again (booking itself tidies with this). */
    @Synchronized
    fun quietly(ctx: Context, change: (MutableList<Alarm>) -> Unit) {
        alarms(ctx)
        change(alarmList!!)
        saveAlarms(ctx)
    }

    private fun saveAlarms(ctx: Context) =write(ctx, "alarms.json", Alarm.listToJson(alarmList!!))

    /** A new id: the time it was made, kept unique. */
    @Synchronized
    fun newId(ctx: Context): Long {
        var id = System.currentTimeMillis()
        val used = alarms(ctx).map { it.id }.toSet() + timers(ctx).map { it.id }.toSet()
        while (id in used) id++
        return id
    }

    // ---- Timers ----

    @Synchronized
    fun timers(ctx: Context): List<Timer> {
        val l = timerList ?: run {
            val out = ArrayList<Timer>()
            try {
                val arr = JSONArray(read(ctx, "timers.json") ?: "[]")
                for (i in 0 until arr.length()) try { out.add(Timer.fromJson(arr.getJSONObject(i))) } catch (e: Exception) { }
            } catch (e: Exception) { }
            out
        }.also { timerList = it }
        return l.toList()
    }

    @Synchronized
    fun timer(ctx: Context, id: Long): Timer? = timers(ctx).firstOrNull { it.id == id }

    @Synchronized
    fun editTimers(ctx: Context, why: String, change: (MutableList<Timer>) -> Unit) {
        timers(ctx)
        change(timerList!!)
        write(ctx, "timers.json", JSONArray().apply { for (t in timerList!!) put(t.toJson()) }.toString())
        changed(ctx, why)
    }

    // ---- The stopwatch ----

    @Synchronized
    fun stopwatch(ctx: Context): Stopwatch = watch ?: (try {
        read(ctx, "stopwatch.json")?.let { Stopwatch.fromJson(JSONObject(it)) }
    } catch (e: Exception) { null } ?: Stopwatch()).also { watch = it }

    @Synchronized
    fun editStopwatch(ctx: Context, change: (Stopwatch) -> Unit) {
        val s = stopwatch(ctx)
        change(s)
        write(ctx, "stopwatch.json", s.toJson().toString())
        Notify.stopwatch(ctx)
        tell()
    }

    // ---- Demo (screenshots) ----

    /** Made-up alarms and timers for the screenshots: memory only, never written over yours. */
    @Synchronized
    fun useDemo(alarms: List<Alarm>, timers: List<Timer>, stopwatch: Stopwatch) {
        demo = true
        alarmList = alarms.toMutableList()
        timerList = timers.toMutableList()
        watch = stopwatch
        tell()
    }

    // ---- Telling ----

    private fun changed(ctx: Context, why: String) {
        Book.all(ctx, why)
        PaneTimerProvider.changed(ctx)
        tell()
    }

    /** Screens that show alarms or timers hear about every change (on the main thread). */
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun tell() {
        if (Looper.myLooper() == Looper.getMainLooper()) listeners.toList().forEach { it() }
        else main.post { listeners.toList().forEach { it() } }
    }
}
