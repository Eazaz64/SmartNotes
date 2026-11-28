package com.eazaz.smartnotes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.eazaz.smartnotes.data.PdfStore
import com.eazaz.smartnotes.pdf.PdfChar
import com.eazaz.smartnotes.pdf.PdfFile
import com.eazaz.smartnotes.pdf.PdfPagesView
import com.eazaz.smartnotes.pdf.PdfTool
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.SmartNotesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * EZ Smart Notes' own PDF reader, used on phones where Google's PDF viewer can't run
 * (for example phones without Google Play system updates).
 */
class PdfReaderActivity : AppCompatActivity() {

    private lateinit var uri: Uri
    private var name = "PDF"
    private var folder = ""
    private val store by lazy { PdfStore(this) }
    private lateinit var file: PdfFile
    private lateinit var view: PdfPagesView

    private var page by mutableIntStateOf(0)
    private var count by mutableIntStateOf(0)
    private var selection by mutableStateOf<String?>(null)
    private var marksTick by mutableIntStateOf(0)
    private var annotating by mutableStateOf(false)
    private var tool by mutableStateOf(PdfTool.PEN)
    private var penIdx by mutableIntStateOf(0)
    private var hlIdx by mutableIntStateOf(0)
    private var sizeIdx by mutableIntStateOf(1)
    private var loadingText by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var askSave by mutableStateOf(false)
    private var searching by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var searchInfo by mutableStateOf("")
    private var searchJob: Job? = null
    private var lastHit: Pair<Int, Int>? = null
    private var pendingOut: File? = null
    private var afterSave: (() -> Unit)? = null

    private val saveCopy = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { target ->
        val out = pendingOut
        pendingOut = null
        if (target == null || out == null) { saving = false; afterSave = null; return@registerForActivityResult }
        lifecycleScope.launch {
            val ok = copyTo(out, target)
            toast(if (ok) R.string.pdf_saved_copy else R.string.pdf_open_failed)
            if (ok) {
                // keep working on the saved copy
                withContext(Dispatchers.IO) { file.close() }
                uri = target
                file = PdfFile(this@PdfReaderActivity, uri)
                view.textSource = { p -> file.pageText(p) }
                view.reload(uri)
            }
            done()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        enableEdgeToEdge()
        uri = intent.data ?: run { finish(); return }
        name = intent.getStringExtra(EXTRA_NAME) ?: DocumentFile.fromSingleUri(this, uri)?.name ?: "PDF"
        folder = intent.getStringExtra(EXTRA_FOLDER) ?: ""
        file = PdfFile(this, uri)
        val start = store.lastPage(uri)
        store.touch(uri, name, start, folder)

        view = PdfPagesView(this).apply {
            textSource = { p -> file.pageText(p) }
            listener = object : PdfPagesView.Listener {
                override fun onOpened(pageCount: Int) { count = pageCount }
                override fun onOpenFailed(error: Throwable) {
                    toast(R.string.pdf_open_failed)
                    finish()
                }
                override fun onPageChanged(page: Int, count: Int) { this@PdfReaderActivity.page = page }
                override fun onSelectionChanged(text: String?) { selection = text }
                override fun onMarksChanged() { marksTick++ }
                override fun onTextLoading(loading: Boolean) { loadingText = loading }
            }
            open(uri, start)
        }
        applyTool()

        setContent {
            SmartNotesTheme {
                view.backdrop = Ez.colors.ground.toArgb()
                Screen()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    selection != null -> view.clearSelection()
                    searching -> closeSearch()
                    view.hasChanges -> askSave = true
                    annotating -> switchAnnotating(false)
                    else -> finish()
                }
            }
        })
    }

    override fun onPause() {
        super.onPause()
        store.touch(uri, name, view.currentPage, folder)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::file.isInitialized) {
            val f = file
            Thread { f.close() }.start()
        }
    }

    // ------------------------------------------------------------------ UI

    @Composable
    private fun Screen() {
        val ez = Ez.colors
        Column(Modifier.fillMaxSize().background(ez.ground)) {
            TopBar()
            if (searching) SearchBar()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                if (loadingText) {
                    CircularProgressIndicator(
                        color = ez.ink, strokeWidth = 2.dp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(22.dp),
                    )
                }
                selection?.let { SelectionBar(it, Modifier.align(Alignment.TopCenter).padding(top = 10.dp)) }
                if (!annotating) {
                    Surface(
                        onClick = { switchAnnotating(true) },
                        shape = CircleShape,
                        color = ez.ink,
                        contentColor = ez.onInk,
                        shadowElevation = 4.dp,
                        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(18.dp).size(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Edit, stringResource(R.string.pdf_annotate)) }
                    }
                }
            }
            if (annotating) AnnotateBar()
        }
        if (askSave) {
            AlertDialog(
                onDismissRequest = { askSave = false },
                containerColor = ez.surface,
                text = { Text(stringResource(R.string.save_changes_q)) },
                confirmButton = {
                    TextButton(onClick = { askSave = false; save { finish() } }) { Text(stringResource(R.string.save), color = ez.ink) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { askSave = false; finish() }) { Text(stringResource(R.string.discard), color = ez.ink) }
                        TextButton(onClick = { askSave = false }) { Text(stringResource(R.string.cancel), color = ez.ink) }
                    }
                },
            )
        }
    }

    @Composable
    private fun TopBar() {
        val ez = Ez.colors
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(ez.ground).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = ez.ink)
            }
            Column(Modifier.weight(1f)) {
                Text(name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ez.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = buildString {
                    if (count > 0) append(stringResource(R.string.pdf_page_of, page + 1, count))
                    if (folder.isNotBlank()) { if (isNotEmpty()) append(" · "); append(folder) }
                }
                if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = ez.muted, maxLines = 1)
            }
            IconButton(onClick = { if (searching) closeSearch() else searching = true }) {
                Icon(Icons.Outlined.Search, stringResource(R.string.pdf_search), tint = ez.ink)
            }
            IconButton(onClick = { share() }) { Icon(Icons.Outlined.Share, stringResource(R.string.share), tint = ez.ink) }
            val changed = marksTick >= 0 && view.hasChanges
            if (saving) {
                CircularProgressIndicator(color = ez.ink, strokeWidth = 2.dp, modifier = Modifier.padding(12.dp).size(24.dp))
            } else if (changed) {
                IconButton(onClick = { save { } }) { Icon(Icons.Filled.Check, stringResource(R.string.save), tint = ez.ink) }
            }
        }
    }

    @Composable
    private fun SearchBar() {
        val ez = Ez.colors
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().background(ez.ground).padding(horizontal = 10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; lastHit = null; searchInfo = "" },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.pdf_search)) },
                supportingText = { Text(searchInfo) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { find(true) }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { find(false) }) { Icon(Icons.Outlined.KeyboardArrowUp, null, tint = ez.ink) }
            IconButton(onClick = { find(true) }) { Icon(Icons.Outlined.KeyboardArrowDown, null, tint = ez.ink) }
        }
    }

    @Composable
    private fun SelectionBar(text: String, modifier: Modifier) {
        val ez = Ez.colors
        Surface(shape = RoundedCornerShape(22.dp), color = ez.ink, contentColor = ez.onInk, shadowElevation = 6.dp, modifier = modifier) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                TextButton(onClick = {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("PDF", text))
                    toast(R.string.copied)
                    view.clearSelection()
                }) {
                    Icon(Icons.Outlined.ContentCopy, null, tint = ez.onInk, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.pdf_copy), color = ez.onInk)
                }
                TextButton(onClick = { view.highlightSelection(HIGHLIGHTS[hlIdx].toArgb()) }) {
                    Icon(Icons.Outlined.Highlight, null, tint = ez.onInk, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tool_highlighter), color = ez.onInk)
                }
                IconButton(onClick = { view.clearSelection() }) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = ez.onInk) }
            }
        }
    }

    @Composable
    private fun AnnotateBar() {
        val ez = Ez.colors
        Column(Modifier.fillMaxWidth().background(ez.surface).navigationBarsPadding().padding(vertical = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            ) {
                ToolButton(PdfTool.PEN, Icons.Outlined.Create, R.string.tool_pen)
                ToolButton(PdfTool.HIGHLIGHTER, Icons.Outlined.Highlight, R.string.tool_highlighter)
                ToolButton(PdfTool.ERASER, Icons.Outlined.CleaningServices, R.string.tool_eraser)
                Spacer(Modifier.width(6.dp))
                val tick = marksTick
                IconButton(enabled = tick >= 0 && view.canUndo, onClick = { view.undo() }) {
                    Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo), tint = if (view.canUndo) ez.ink else ez.line)
                }
                IconButton(enabled = tick >= 0 && view.canRedo, onClick = { view.redo() }) {
                    Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo), tint = if (view.canRedo) ez.ink else ez.line)
                }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = { switchAnnotating(false) }) { Text(stringResource(R.string.done), color = ez.ink, fontWeight = FontWeight.Bold) }
            }
            if (tool != PdfTool.ERASER) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    val colors = if (tool == PdfTool.HIGHLIGHTER) HIGHLIGHTS else PENS
                    val sel = if (tool == PdfTool.HIGHLIGHTER) hlIdx else penIdx
                    colors.forEachIndexed { i, c ->
                        Box(
                            Modifier.padding(end = 10.dp).size(30.dp)
                                .border(if (i == sel) 2.5.dp else 1.dp, if (i == sel) ez.ink else ez.line, CircleShape)
                                .padding(4.dp).background(c, CircleShape)
                                .clickable { if (tool == PdfTool.HIGHLIGHTER) hlIdx = i else penIdx = i; applyTool() },
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    SIZES.forEachIndexed { i, s ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(end = 8.dp).size(32.dp)
                                .background(if (i == sizeIdx) ez.soft else Color.Transparent, CircleShape)
                                .clickable { sizeIdx = i; applyTool() },
                        ) { Box(Modifier.size((4 + s * 4).dp).background(ez.ink, CircleShape)) }
                    }
                }
            }
            Text(
                stringResource(R.string.pdf_two_fingers),
                fontSize = 11.sp, color = ez.muted,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    @Composable
    private fun ToolButton(t: PdfTool, icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int) {
        val ez = Ez.colors
        val on = tool == t
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 2.dp)
                .background(if (on) ez.soft else Color.Transparent, RoundedCornerShape(14.dp))
                .clickable { tool = t; applyTool() }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(icon, null, tint = ez.ink, modifier = Modifier.size(22.dp))
            Text(stringResource(label), fontSize = 11.sp, color = ez.ink)
        }
    }

    // ------------------------------------------------------------------ actions

    private fun switchAnnotating(on: Boolean) {
        annotating = on
        if (on) view.clearSelection()
        applyTool()
    }

    private fun applyTool() {
        view.tool = if (annotating) tool else PdfTool.NONE
        view.penColor = PENS[penIdx].toArgb()
        view.highlightColor = HIGHLIGHTS[hlIdx].toArgb()
        val k = SIZES[sizeIdx]
        view.penWidth = 0.0022f * k
        view.highlightWidth = 0.012f * k
    }

    private fun closeSearch() {
        searching = false
        searchJob?.cancel()
        searchInfo = ""
        lastHit = null
        view.clearSelection()
    }

    /** Finds the next (or previous) place with the search words. */
    private fun find(forward: Boolean) {
        val q = query.trim()
        if (q.isEmpty() || count == 0) return
        searchJob?.cancel()
        val from = lastHit
        val n = count
        searchJob = lifecycleScope.launch {
            searchInfo = getString(R.string.pdf_searching)
            val hit = withContext(Dispatchers.IO) {
                val startPage = from?.first ?: view.currentPage
                for (step in 0..n) {
                    if (!isActive) return@withContext null
                    val p = if (forward) (startPage + step) % n else ((startPage - step) % n + n) % n
                    val chars = runCatching { file.pageText(p) }.getOrDefault(emptyList())
                    val s = String(CharArray(chars.size) { chars[it].c })
                    val idx = when {
                        step == 0 && from != null && forward -> s.indexOf(q, from.second + 1, ignoreCase = true)
                        step == 0 && from != null -> if (from.second > 0) s.lastIndexOf(q, from.second - 1, ignoreCase = true) else -1
                        step == 0 && from == null -> s.indexOf(q, ignoreCase = true)
                        forward -> s.indexOf(q, ignoreCase = true)
                        else -> s.lastIndexOf(q, ignoreCase = true)
                    }
                    if (idx >= 0) return@withContext Triple(p, idx, chars)
                    if (step == n && from == null) break
                }
                null
            }
            if (hit == null) {
                searchInfo = getString(R.string.pdf_not_found)
            } else {
                searchInfo = getString(R.string.pdf_page_of, hit.first + 1, n)
                lastHit = hit.first to hit.second
                view.showMatch(hit.first, hit.third, hit.second, hit.second + q.length - 1)
            }
        }
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.share))) }
    }

    /** Writes the marks into the PDF; [then] runs afterwards. */
    private fun save(then: () -> Unit) {
        if (saving) return
        if (!view.hasChanges) { toast(R.string.nothing_to_save); then(); return }
        saving = true
        afterSave = then
        val marks = view.marks.toList()
        lifecycleScope.launch {
            val out = File(cacheDir, "pdf_out.pdf")
            val written = withContext(Dispatchers.IO) {
                runCatching { file.writeMarks(marks, out); true }
            }
            if (written.isFailure) {
                saving = false
                afterSave = null
                Toast.makeText(this@PdfReaderActivity, getString(R.string.pdf_save_failed, written.exceptionOrNull()?.message ?: "?"), Toast.LENGTH_LONG).show()
                return@launch
            }
            if (withContext(Dispatchers.IO) { store.canWrite(uri) }) {
                val ok = copyTo(out, uri)
                toast(if (ok) R.string.pdf_saved else R.string.pdf_open_failed)
                if (ok) {
                    withContext(Dispatchers.IO) { file.close() }
                    view.reload(uri)
                }
                done()
            } else {
                toast(R.string.pdf_read_only)
                pendingOut = out
                saveCopy.launch(name.removeSuffix(".pdf").removeSuffix(".PDF") + " (annotated).pdf")
            }
        }
    }

    private fun done() {
        saving = false
        marksTick++
        val then = afterSave
        afterSave = null
        then?.invoke()
    }

    private suspend fun copyTo(src: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            contentResolver.openOutputStream(target, "wt")!!.use { out -> src.inputStream().use { it.copyTo(out) } }
            true
        }.getOrDefault(false)
    }

    private fun toast(res: Int) = Toast.makeText(this, getString(res), Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_FOLDER = "folder"

        private val PENS = listOf(Color(0xFF1F1F1F), Color(0xFFE03131), Color(0xFF1971C2), Color(0xFF2F9E44), Color(0xFFF08C00))
        private val HIGHLIGHTS = listOf(Color(0xFFFFD43B), Color(0xFF69DB7C), Color(0xFFFF8CC6), Color(0xFF74C0FC), Color(0xFFFFA94D))
        private val SIZES = listOf(1f, 2f, 3.5f)

        fun launchIntent(context: Context, uri: Uri, name: String, folder: String) =
            Intent(context, PdfReaderActivity::class.java)
                .setData(uri)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_FOLDER, folder)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
}
