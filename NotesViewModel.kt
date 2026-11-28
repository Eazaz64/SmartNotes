package com.eazaz.smartnotes

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eazaz.smartnotes.data.AppData
import com.eazaz.smartnotes.data.Note
import com.eazaz.smartnotes.data.NoteRepository
import com.eazaz.smartnotes.data.Drawing
import com.eazaz.smartnotes.data.DrawingRenderer
import com.eazaz.smartnotes.data.ImageStore
import com.eazaz.smartnotes.data.NoteImage
import com.eazaz.smartnotes.data.TextGrabber
import kotlinx.coroutines.Dispatchers
import com.eazaz.smartnotes.calc.CalcEngine
import com.eazaz.smartnotes.data.CalcSettings
import com.eazaz.smartnotes.data.SettingsStore
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class NotesViewModel(app: Application) : AndroidViewModel(app) {

    val images = ImageStore(app)
    private val repo = NoteRepository(app, images)
    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val settingsStore = SettingsStore(app)
    private val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<CalcSettings> = _settings.asStateFlow()

    private fun changeSettings(change: (CalcSettings) -> CalcSettings) {
        _settings.update(change)
        settingsStore.save(_settings.value)
    }

    fun setDefaultMode(mode: CalcEngine.Mode) = changeSettings { it.copy(defaultMode = mode) }
    fun setDefaultOp(op: Char) = changeSettings { it.copy(defaultOp = op) }
    fun setWord(word: String, op: Char) {
        val w = word.trim().lowercase()
        if (w.isNotEmpty()) changeSettings { it.copy(words = it.words + (w to op)) }
    }
    fun removeWord(word: String) = changeSettings { it.copy(words = it.words - word) }
    fun resetWords() = changeSettings { it.copy(words = CalcEngine.Config.defaultWords()) }

    private val idGen = AtomicLong(System.currentTimeMillis())
    fun newId(): Long = idGen.incrementAndGet()

    init {
        viewModelScope.launch {
            val weekAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
            val loadedData = repo.load()
            _data.value = loadedData.copy(
                notes = loadedData.notes.filter { (it.trashedAt ?: Long.MAX_VALUE) > weekAgo && !it.isEmpty },
            )
            val maxId = _data.value.notes.flatMap { n -> listOf(n.id) + n.items.map { it.id } }.maxOrNull() ?: 0
            if (maxId >= idGen.get()) idGen.set(maxId + 1)
            _loaded.value = true
            launchAutoSave()
            cleanupImages()
        }
    }

    @OptIn(FlowPreview::class)
    private fun launchAutoSave() {
        viewModelScope.launch {
            _data.drop(1).debounce(400).collect { repo.save(it) }
        }
    }

    /** Called when the app goes to background so nothing typed is lost. */
    fun saveNow() {
        val snapshot = _data.value
        if (!_loaded.value) return
        viewModelScope.launch { withContext(NonCancellable) { repo.save(snapshot) } }
    }

    fun note(id: Long): Note? = _data.value.notes.firstOrNull { it.id == id }

    fun createNote(checklist: Boolean, label: String?): Long {
        val id = newId()
        val note = Note(
            id = id,
            isChecklist = checklist,
            items = if (checklist) listOf(com.eazaz.smartnotes.data.CheckItem(newId(), "")) else emptyList(),
            labels = listOfNotNull(label),
        )
        _data.update { it.copy(notes = listOf(note) + it.notes) }
        return id
    }

    fun updateNote(note: Note) {
        _data.update { d ->
            d.copy(notes = d.notes.map { if (it.id == note.id) note.copy(updated = System.currentTimeMillis()) else it })
        }
    }

    private fun modify(id: Long, change: (Note) -> Note) {
        _data.update { d -> d.copy(notes = d.notes.map { if (it.id == id) change(it) else it }) }
    }

    fun togglePin(id: Long) = modify(id) { it.copy(pinned = !it.pinned) }
    fun setArchived(id: Long, archived: Boolean) = modify(id) { it.copy(archived = archived, pinned = if (archived) false else it.pinned) }
    fun trash(id: Long) = modify(id) { it.copy(trashedAt = System.currentTimeMillis(), pinned = false) }
    fun restore(id: Long) = modify(id) { it.copy(trashedAt = null) }

    fun deleteForever(id: Long) {
        _data.update { d -> d.copy(notes = d.notes.filterNot { it.id == id }) }
        cleanupImages()
    }

    fun emptyTrash() {
        _data.update { d -> d.copy(notes = d.notes.filterNot { it.isTrashed }) }
        cleanupImages()
    }

    private fun cleanupImages() {
        val used = _data.value.notes.flatMap { it.images }
        viewModelScope.launch(Dispatchers.IO) { images.cleanup(used) }
    }

    // ---------- pictures

    /** Adds pictures from the gallery or camera to a note. */
    fun addImages(noteId: Long, uris: List<Uri>, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            val added = uris.mapNotNull { images.importImage(it, newId()) }
            if (added.isNotEmpty()) modify(noteId) { it.copy(images = it.images + added, updated = System.currentTimeMillis()) }
            onDone?.invoke()
        }
    }

    fun removeImage(noteId: Long, img: NoteImage) {
        modify(noteId) { it.copy(images = it.images.filterNot { i -> i.id == img.id }, updated = System.currentTimeMillis()) }
        viewModelScope.launch(Dispatchers.IO) { images.delete(img) }
    }

    /** What to open in the drawing screen for [img]: its strokes, or an empty mark-up over the photo. */
    suspend fun startDrawing(img: NoteImage): Drawing? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        img.drawing?.let { name ->
            runCatching { Drawing.fromJson(images.file(name).readText()) }.getOrNull()?.let { return@withContext it }
        }
        // a plain photo: start a mark-up on top of it
        val f = images.file(img.file)
        if (!f.exists()) return@withContext null
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (o.outWidth / sample > ImageStore.MAX_SIDE || o.outHeight / sample > ImageStore.MAX_SIDE) sample *= 2
        Drawing(o.outWidth / sample, o.outHeight / sample, false, emptyList(), background = img.file)
    }

    /**
     * Saves a drawing or mark-up into the note, replacing [old] when editing.
     * Removing every stroke from a mark-up gives back the plain photo; an empty drawing is removed.
     */
    fun saveDrawing(noteId: Long, old: NoteImage?, drawing: Drawing) {
        viewModelScope.launch {
            val id = old?.id ?: newId()
            val bg = drawing.background
            if (drawing.strokes.isEmpty()) {
                when {
                    old == null -> {}
                    bg != null && old.drawing != null -> { // back to the plain photo
                        val plain = NoteImage(id, bg)
                        modify(noteId) { n -> n.copy(images = n.images.map { if (it.id == id) plain else it }) }
                        kotlinx.coroutines.withContext(Dispatchers.IO) { images.deleteFiles(old.file, old.drawing) }
                    }
                    bg == null -> removeImage(noteId, old)
                }
                return@launch
            }
            val bmp = kotlinx.coroutines.withContext(Dispatchers.Default) {
                if (bg != null) images.loadFull(bg)?.let { photo -> DrawingRenderer.onPhoto(drawing, photo).also { photo.recycle() } }
                else DrawingRenderer.toBitmap(drawing)
            } ?: return@launch
            val stamp = System.currentTimeMillis()
            val img = NoteImage(id, "draw_${id}_$stamp.webp", "draw_${id}_$stamp.draw.json", source = bg)
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                images.saveBitmap(bmp, img.file, quality = 90)
                images.file(img.drawing!!).writeText(drawing.toJson())
                bmp.recycle()
                // remove the old version, but never the original photo under a mark-up
                if (old != null) images.deleteFiles(old.drawing, old.file.takeIf { it != bg })
            }
            modify(noteId) { n ->
                val list = if (old != null && n.images.any { it.id == old.id }) n.images.map { if (it.id == old.id) img else it }
                else n.images + img
                n.copy(images = list, updated = System.currentTimeMillis())
            }
        }
    }

    /** Reads the text in a picture and adds it to the note. Returns the number of lines added (-1 = error). */
    suspend fun grabText(noteId: Long, img: NoteImage): Int {
        val text = TextGrabber.read(getApplication<Application>(), images.file(img.source ?: img.file)) ?: return -1
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return 0
        modify(noteId) { n ->
            val updated = if (n.isChecklist) n.copy(items = n.items.filter { it.text.isNotBlank() } +
                lines.map { com.eazaz.smartnotes.data.CheckItem(newId(), it) })
            else n.copy(content = if (n.content.isBlank()) lines.joinToString("\n") else n.content.trimEnd() + "\n\n" + lines.joinToString("\n"))
            updated.copy(updated = System.currentTimeMillis())
        }
        return lines.size
    }

    /** Removes the note if the user left it empty. Returns true if it was discarded. */
    fun discardIfEmpty(id: Long): Boolean {
        val n = note(id) ?: return false
        if (n.isEmpty) {
            deleteForever(id)
            return true
        }
        return false
    }

    // ---------- labels

    fun addLabel(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _data.update { d ->
            if (d.labels.any { it.equals(clean, true) }) d else d.copy(labels = (d.labels + clean).sortedBy { it.lowercase() })
        }
    }

    fun deleteLabel(name: String) {
        _data.update { d ->
            d.copy(
                labels = d.labels - name,
                notes = d.notes.map { if (name in it.labels) it.copy(labels = it.labels - name) else it },
            )
        }
    }

    fun toggleLabel(id: Long, label: String) = modify(id) {
        it.copy(labels = if (label in it.labels) it.labels - label else it.labels + label)
    }

    // ---------- backup

    suspend fun exportBackup(uri: Uri): Boolean = runCatching { repo.exportTo(uri, _data.value) }.isSuccess

    /** Merges a backup into current notes. Returns number of notes restored, or -1 on failure. */
    suspend fun importBackup(uri: Uri): Int {
        val incoming = runCatching { repo.importFrom(uri) }.getOrNull() ?: return -1
        _data.update { d ->
            val byId = d.notes.associateBy { it.id }.toMutableMap()
            incoming.notes.forEach { byId[it.id] = it }
            d.copy(
                notes = byId.values.sortedByDescending { it.updated },
                labels = (d.labels + incoming.labels).distinctBy { it.lowercase() }.sortedBy { it.lowercase() },
            )
        }
        val maxId = incoming.notes.flatMap { n -> listOf(n.id) + n.items.map { it.id } }.maxOrNull() ?: 0
        if (maxId >= idGen.get()) idGen.set(maxId + 1)
        return incoming.notes.size
    }
}
