package com.sahalikhon.yoink.util

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Writes uncaught exceptions to crash-log.txt so a phone crash is diagnosable. */
object CrashLog {
    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(appContext, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Last recorded crash/error text (newest last), capped for display/share. */
    fun read(context: Context): String {
        val candidates = listOfNotNull(
            context.getExternalFilesDir(null)?.let { File(it, "crash-log.txt") },
            File(context.filesDir, "crash-log.txt")
        )
        val text = candidates.firstOrNull { it.isFile && it.length() > 0L }
            ?.let { runCatching { it.readText() }.getOrNull() }
            .orEmpty()
        return text.takeLast(30_000)
    }

    /** Records a caught-but-serious failure (download start etc.) for diagnosis. */
    fun record(context: Context, tag: String, error: Throwable) {
        runCatching { write(context.applicationContext, Thread.currentThread(), error, tag) }
    }

    private fun write(context: Context, thread: Thread, error: Throwable, tag: String = "uncaught") {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val text = "\n=== Nabbo crash $time [$tag] thread=${thread.name} ===\n$sw\n"
        // App external files: always writable, no permission needed.
        runCatching {
            context.getExternalFilesDir(null)?.let { dir ->
                dir.mkdirs()
                File(dir, "crash-log.txt").appendText(text)
            }
        }
        // Best effort public Download/Nabbo (may be blocked by scoped storage).
        runCatching {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Nabbo"
            )
            dir.mkdirs()
            File(dir, "crash-log.txt").appendText(text)
        }
        runCatching { File(context.filesDir, "crash-log.txt").appendText(text) }
    }
}
