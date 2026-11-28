package com.eazaz.smartnotes

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves the details of a crash so the app can show them (with a Copy button) the next time it opens.
 * Also remembers when the PDF annotation viewer crashed, so the plain viewer is used instead.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"
    private const val PREFS = "crash"
    private const val KEY_PDF_EDIT_CRASHED = "pdf_edit_crashed"
    private const val KEY_IN_PDF = "in_pdf_editor"
    private const val KEY_OPENING = "pdf_opening"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(app, previous))
    }

    private class Handler(val app: Context, val previous: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val inPdf = prefs.getBoolean(KEY_IN_PDF, false)
                if (inPdf) prefs.edit().putBoolean(KEY_PDF_EDIT_CRASHED, true).commit()
                val header = buildString {
                    appendLine("EZ Smart Notes ${BuildConfigInfo.version(app)} crash")
                    appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()))
                    appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine("SDK extension (S): ${sdkExtension()}")
                    if (inPdf) appendLine("Screen: PDF viewer (annotation)")
                    appendLine()
                }
                File(app.filesDir, FILE).writeText(header + sw.toString().take(12000))
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** The saved crash text, or null. */
    fun pending(context: Context): String? {
        val f: File = File(context.filesDir, FILE)
        return if (f.exists()) f.readText(Charsets.UTF_8) else null
    }

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    /** True if Google's PDF viewer crashed or never finished opening before: use the built-in reader. */
    fun pdfEditorCrashed(context: Context): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getBoolean(KEY_PDF_EDIT_CRASHED, false) || p.getBoolean(KEY_OPENING, false)
    }

    fun resetPdfEditor(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PDF_EDIT_CRASHED, false).putBoolean(KEY_OPENING, false).apply()
    }

    /** Google's viewer needs Android 12+ with Google Play system updates (SDK extension 13). */
    fun googleViewerSupported(): Boolean = sdkExtension() >= 13

    /** Use Google's viewer only where it can run and has not failed before. */
    fun useGoogleViewer(context: Context): Boolean = googleViewerSupported() && !pdfEditorCrashed(context)

    /** Set while Google's viewer is opening a file; if the app dies before it finishes, the built-in reader is used next time. */
    fun setOpening(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OPENING, value).commit()
    }

    /** Marks that the annotation viewer is on screen (so a crash there can be recognised). */
    fun setInPdfEditor(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_IN_PDF, value).commit()
    }

    fun sdkExtension(): Int = if (Build.VERSION.SDK_INT >= 30) {
        runCatching { android.os.ext.SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) }.getOrDefault(-1)
    } else -1
}

private object BuildConfigInfo {
    fun version(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }.getOrDefault("")
}
