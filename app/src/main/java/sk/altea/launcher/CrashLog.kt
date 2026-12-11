package sk.altea.launcher

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Záznam pádov: pri páde uloží chybu do súboru crash.txt,
 * launcher ju pri ďalšom spustení ukáže (a dá sa skopírovať).
 */
object CrashLog {

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "crash.txt")
    /** Posledný pád ostáva uložený aj po zavretí dialógu (diagnostika na karte hudby). */
    private fun lastFile(ctx: Context) = File(ctx.applicationContext.filesDir, "crash_last.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(app, prev))
    }

    fun read(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

    fun clear(ctx: Context) {
        val f = file(ctx)
        if (f.exists()) {
            val last = lastFile(ctx)
            last.delete()
            if (!f.renameTo(last)) f.delete()
        }
    }

    /** Posledný pád – nový (crash.txt) alebo už zobrazený (crash_last.txt); null = žiadny. */
    fun readLast(ctx: Context): String? =
        read(ctx) ?: lastFile(ctx).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

    private class Handler(
        private val app: Context,
        private val prev: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val version = runCatching {
                    app.packageManager.getPackageInfo(app.packageName, 0).versionName
                }.getOrNull() ?: "?"
                val text = buildString {
                    append("Polaris ").append(version).append('\n')
                    append(SimpleDateFormat("d.M.yyyy HH:mm:ss", Locale.US).format(Date())).append('\n')
                    append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                    append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
                    append("Vlákno: ").append(t.name).append("\n\n")
                    append(sw.toString().take(12_000))
                }
                file(app).writeText(text)
            }
            prev?.uncaughtException(t, e)
        }
    }
}
