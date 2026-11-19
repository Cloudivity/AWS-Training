package com.neurocompass.app.data

import android.content.Context
import android.os.Build
import com.neurocompass.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Journal d'erreurs local (OPS-01 : traçabilité des erreurs). Uniquement des informations
 * techniques, stockées sur l'appareil, exportables par l'utilisateur s'il le souhaite.
 */
object ErrorLog {

    private const val FILE = "erreurs.log"
    private const val MAX_BYTES = 64 * 1024

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(app, "PLANTAGE", error, thread.name) }
            previous?.uncaughtException(thread, error)
        }
    }

    @Synchronized
    fun record(context: Context, tag: String, error: Throwable, thread: String? = null) {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            .lines().take(60).joinToString("\n")
        val entry = buildString {
            append("=== ").append(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
            append(" · v").append(BuildConfig.VERSION_NAME)
            append(" · Android ").append(Build.VERSION.SDK_INT)
            append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" ===\n")
            append(tag)
            thread?.let { append(" (fil : ").append(it).append(')') }
            append('\n').append(trace).append("\n\n")
        }
        val file = File(context.filesDir, FILE)
        file.appendText(entry)
        if (file.length() > MAX_BYTES) {
            val text = file.readText()
            file.writeText(text.substring(text.length - MAX_BYTES / 2).substringAfter("=== ").let { "=== $it" })
        }
    }

    fun read(context: Context): String = File(context.filesDir, FILE).takeIf { it.exists() }?.readText().orEmpty()

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }
}
