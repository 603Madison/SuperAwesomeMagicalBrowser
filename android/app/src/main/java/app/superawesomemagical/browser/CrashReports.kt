package app.superawesomemagical.browser

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What went wrong last time, as text for the person to send on if they want to: Java crashes in the app, written down
 * as they happen, and (from Android 11) why the app's processes ended, which also covers crashes in Gecko's own code,
 * in the pages' processes, and freezes. Nothing leaves the phone unless they share it.
 */
object CrashReports {
    private const val FILE = "last-crash.txt"
    private val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    /** Writes down a Java crash before Android ends the process. Every process of the app calls this. */
    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                file.appendText(
                    "Crash in ${Application.getProcessName()}, thread ${thread.name}, at ${time.format(Date())}\n" +
                        Log.getStackTraceString(error) + "\n",
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** A report of what went wrong since the app last looked, or null when nothing did. Reads files: not on the main thread. */
    fun collect(context: Context): String? {
        val prefs = context.getSharedPreferences("crash-reports", Context.MODE_PRIVATE)
        val since = prefs.getLong("checked", 0L)
        val found = mutableListOf<String>()

        val file = File(context.filesDir, FILE)
        if (file.exists()) {
            found += file.readText().take(20_000)
            file.delete()
        }

        var newest = since
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val exits = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 30)
            for (exit in exits) {
                if (exit.timestamp <= since) continue
                newest = maxOf(newest, exit.timestamp)
                if (unexpected(exit.reason, exit.importance)) found += describe(exit)
            }
        }
        prefs.edit().putLong("checked", maxOf(newest, System.currentTimeMillis())).apply()
        if (found.isEmpty()) return null

        return buildString {
            appendLine("SuperAwesomeMagical Browser ${BuildConfig.VERSION_NAME} for Android")
            appendLine("GeckoView ${org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION} (${org.mozilla.geckoview.BuildConfig.MOZ_APP_BUILDID})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            found.forEach { appendLine(it.trimEnd()); appendLine() }
        }
    }

    /**
     * The ends worth reporting: crashes and freezes in any of the app's processes, and running out of memory while
     * on screen. (Android ending a process in the background to save memory is normal.)
     */
    @RequiresApi(Build.VERSION_CODES.R)
    internal fun unexpected(reason: Int, importance: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        -> true
        ApplicationExitInfo.REASON_LOW_MEMORY -> importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        else -> false
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun describe(exit: ApplicationExitInfo): String = buildString {
        val reason = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> "crashed (Java)"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed (native code)"
            ApplicationExitInfo.REASON_ANR -> "froze (not responding)"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "was stopped for memory while on screen"
            ApplicationExitInfo.REASON_SIGNALED -> "was stopped by the system (signal ${exit.status})"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "was stopped for using too much of the phone"
            ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself (status ${exit.status})"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "was closed by you"
            ApplicationExitInfo.REASON_USER_STOPPED -> "was force-stopped"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "ended because something it needed did"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "was restarted for a permission change"
            ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "was updated"
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "was restarted (app turned off or on)"
            ApplicationExitInfo.REASON_FREEZER -> "was stopped while frozen in the background"
            ApplicationExitInfo.REASON_MEMORY_LIMITER -> "was stopped for using too much memory"
            ApplicationExitInfo.REASON_ANOMALY -> "was stopped for behaving oddly"
            ApplicationExitInfo.REASON_OTHER -> "was stopped by the system"
            else -> "ended (reason ${exit.reason})"
        }
        appendLine("${time.format(Date(exit.timestamp))}: ${exit.processName} $reason")
        exit.description?.let { appendLine("  $it") }
        appendLine("  status ${exit.status}, importance ${exit.importance}, memory ${exit.pss / 1024} MB (pss) ${exit.rss / 1024} MB (rss)")
        val trace = runCatching { exit.traceInputStream?.use { it.readBytes() } }.getOrNull() ?: return@buildString
        when (exit.reason) {
            // A freeze's trace is text: the threads' stacks.
            ApplicationExitInfo.REASON_ANR -> trace.decodeToString().lineSequence().take(150).forEach { appendLine("  $it") }
            // A native crash's is a tombstone in protobuf; the frames' names are readable strings in it.
            ApplicationExitInfo.REASON_CRASH_NATIVE -> nativeFrames(trace).forEach { appendLine("  $it") }
            else -> Unit // no other kind of exit leaves a trace worth reading
        }
    }

    /** The readable bits of a tombstone that say where a native crash happened: libraries, functions, abort messages. */
    internal fun nativeFrames(tombstone: ByteArray, limit: Int = 120): List<String> {
        val strings = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.length >= 6) strings += current.toString()
            current.clear()
        }
        for (byte in tombstone) {
            val c = byte.toInt() and 0xff
            if (c in 0x20..0x7e) current.append(c.toChar()) else flush()
        }
        flush()
        return strings
            .filter { s -> ".so" in s || "::" in s || "Abort" in s || "abort" in s || "SIG" in s || "MOZ_" in s || "Crash" in s }
            .distinct()
            .take(limit)
    }
}
