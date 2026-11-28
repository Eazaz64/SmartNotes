package com.eazaz.smartnotes.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Everything the app stores. Kept as one JSON file so it can later sync to a cloud account. */
data class AppData(
    val notes: List<Note> = emptyList(),
    val labels: List<String> = emptyList(),
)

/**
 * Offline storage: notes live in app-private storage as JSON.
 * Swap this class (or add a sync layer next to it) when moving to login + cloud sync.
 */
class NoteRepository(context: Context, private val images: ImageStore) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "notes.json")
    private val mutex = Mutex()

    suspend fun load(): AppData = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!file.exists()) return@withLock AppData()
            runCatching { decode(file.readText()) }.getOrElse { AppData() }
        }
    }

    suspend fun save(data: AppData) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val tmp = File(file.parentFile, "notes.json.tmp")
            tmp.writeText(encode(data))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    /** Backup = one .zip with notes.json and every picture. */
    suspend fun exportTo(uri: Uri, data: AppData) = withContext(Dispatchers.IO) {
        appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("notes.json"))
                zip.write(encode(data).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                data.notes.flatMap { it.images }.flatMap { listOfNotNull(it.file, it.drawing, it.source) }.distinct().forEach { name ->
                    val f = images.file(name)
                    if (f.exists()) {
                        zip.putNextEntry(ZipEntry("images/" + f.name))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        } ?: error("Cannot open file")
    }

    /** Reads a .zip backup (or an older plain .json backup). */
    suspend fun importFrom(uri: Uri): AppData = withContext(Dispatchers.IO) {
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot open file")
        if (bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            var json: String? = null
            ZipInputStream(bytes.inputStream()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    val name = e.name.substringAfterLast('/')
                    when {
                        e.isDirectory || name.isEmpty() -> {}
                        e.name == "notes.json" -> json = zip.readBytes().toString(Charsets.UTF_8)
                        e.name.startsWith("images/") && !name.startsWith(".") ->
                            images.file(name).outputStream().use { zip.copyTo(it) }
                    }
                    e = zip.nextEntry
                }
            }
            decode(json ?: error("No notes in backup"))
        } else {
            decode(bytes.toString(Charsets.UTF_8))
        }
    }

    companion object {
        private const val VERSION = 1

        fun encode(data: AppData): String = JSONObject().apply {
            put("app", "SmartNotes")
            put("version", VERSION)
            put("labels", JSONArray(data.labels))
            put("notes", JSONArray().apply { data.notes.forEach { put(it.toJson()) } })
        }.toString()

        fun decode(text: String): AppData {
            val o = JSONObject(text)
            val notesArr = o.getJSONArray("notes")
            val labelsArr = o.optJSONArray("labels") ?: JSONArray()
            return AppData(
                notes = (0 until notesArr.length()).map { Note.fromJson(notesArr.getJSONObject(it)) },
                labels = (0 until labelsArr.length()).map { labelsArr.getString(it) },
            )
        }
    }
}
