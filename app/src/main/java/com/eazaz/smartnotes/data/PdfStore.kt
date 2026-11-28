package com.eazaz.smartnotes.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A folder or PDF shown in the PDFs tab. */
data class PdfEntry(val name: String, val uri: Uri, val isFolder: Boolean, val size: Long, val modified: Long)

data class RecentPdf(val uri: String, val name: String, val page: Int, val time: Long, val folder: String)

/**
 * PDFs live in the user's own folders. The user picks folders once (Android asks for permission);
 * the app remembers them, lists sub-folders and PDFs, and keeps a list of recently opened files.
 *
 * Reading and annotating happen in [com.eazaz.smartnotes.PdfViewerActivity].
 */
class PdfStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("pdfs", Context.MODE_PRIVATE)

    // ---------- folders

    fun folders(): List<Uri> = prefs.getStringSet("folders", emptySet())!!.sorted().map(Uri::parse)

    fun addFolder(tree: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        prefs.edit().putStringSet("folders", prefs.getStringSet("folders", emptySet())!! + tree.toString()).apply()
    }

    fun removeFolder(tree: Uri) {
        runCatching {
            app.contentResolver.releasePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        prefs.edit().putStringSet("folders", prefs.getStringSet("folders", emptySet())!! - tree.toString()).apply()
    }

    fun folderName(tree: Uri): String =
        DocumentFile.fromTreeUri(app, tree)?.name ?: tree.lastPathSegment?.substringAfterLast(':') ?: "Folder"

    /** Sub-folders first, then PDFs, both A–Z. [dir] is a folder's tree or document Uri. */
    suspend fun list(dir: Uri, isTree: Boolean): List<PdfEntry> = withContext(Dispatchers.IO) {
        val doc = (if (isTree) DocumentFile.fromTreeUri(app, dir) else DocumentFile.fromSingleUri(app, dir)) ?: return@withContext emptyList()
        doc.listFiles().mapNotNull { f ->
            val name = f.name ?: return@mapNotNull null
            if (name.startsWith(".")) return@mapNotNull null
            when {
                f.isDirectory -> PdfEntry(name, f.uri, true, 0, f.lastModified())
                f.type == "application/pdf" || name.endsWith(".pdf", true) -> PdfEntry(name, f.uri, false, f.length(), f.lastModified())
                else -> null
            }
        }.sortedWith(compareBy<PdfEntry>({ !it.isFolder }, { it.name.lowercase() }))
    }

    /** Child folder as a DocumentFile (keeps tree permission). */
    fun child(folderUri: Uri): DocumentFile? = DocumentFile.fromTreeUri(app, folderUri)

    // ---------- recents

    fun recents(): List<RecentPdf> = runCatching {
        val arr = JSONArray(prefs.getString("recents", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            RecentPdf(o.getString("u"), o.getString("n"), o.optInt("p"), o.optLong("t"), o.optString("f"))
        }
    }.getOrDefault(emptyList())

    fun touch(uri: Uri, name: String, page: Int, folder: String) {
        val list = listOf(RecentPdf(uri.toString(), name, page, System.currentTimeMillis(), folder)) +
            recents().filter { it.uri != uri.toString() }
        val arr = JSONArray()
        list.take(15).forEach {
            arr.put(JSONObject().put("u", it.uri).put("n", it.name).put("p", it.page).put("t", it.time).put("f", it.folder))
        }
        prefs.edit().putString("recents", arr.toString()).apply()
    }

    fun lastPage(uri: Uri): Int = recents().firstOrNull { it.uri == uri.toString() }?.page ?: 0

    fun canWrite(uri: Uri): Boolean = runCatching {
        app.contentResolver.openFileDescriptor(uri, "rw")?.use { true } ?: false
    }.getOrDefault(false)
}
