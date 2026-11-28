package com.eazaz.smartnotes

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import com.eazaz.smartnotes.data.PdfStore
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eazaz.smartnotes.ui.CloseReason
import com.eazaz.smartnotes.ui.EditorScreen
import com.eazaz.smartnotes.data.Drawing
import com.eazaz.smartnotes.ui.DrawingScreen
import com.eazaz.smartnotes.ui.HelpScreen
import com.eazaz.smartnotes.ui.HomeScreen
import com.eazaz.smartnotes.ui.SettingsScreen
import com.eazaz.smartnotes.ui.theme.SmartNotesTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val vm: NotesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        enableEdgeToEdge()
        setContent {
            SmartNotesTheme { App(vm) }
        }
    }

    override fun onStop() {
        super.onStop()
        vm.saveNow()
    }
}

@Composable
private fun App(vm: NotesViewModel) {
    val data by vm.data.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }
    // The instructions open by themselves the first time the app is used.
    var showHelp by rememberSaveable { mutableStateOf(!prefs.getBoolean("seen_help", false)) }
    fun closeHelp() {
        showHelp = false
        prefs.edit().putBoolean("seen_help", true).apply()
    }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val pdfStore = remember { PdfStore(context) }
    // details of a crash from last time, shown once so they can be copied and sent
    var crash by remember { mutableStateOf(CrashLog.pending(context)) }
    crash?.let { text ->
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { CrashLog.clear(context); crash = null },
            title = { androidx.compose.material3.Text(context.getString(R.string.crash_title)) },
            text = {
                androidx.compose.foundation.layout.Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                ) {
                    androidx.compose.material3.Text(context.getString(R.string.crash_body))
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        androidx.compose.material3.Text(
                            text,
                            fontSize = 11.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                    android.widget.Toast.makeText(context, context.getString(R.string.copied), android.widget.Toast.LENGTH_SHORT).show()
                    CrashLog.clear(context); crash = null
                }) { androidx.compose.material3.Text(context.getString(R.string.copy_all)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { CrashLog.clear(context); crash = null }) {
                    androidx.compose.material3.Text(context.getString(R.string.done))
                }
            },
        )
    }
    var startAction by rememberSaveable { mutableStateOf<String?>(null) }
    var drawingFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var drawingImageId by rememberSaveable { mutableStateOf<Long?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun message(text: String, undo: (() -> Unit)? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = if (undo != null) context.getString(R.string.undo) else null,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (!loaded) return@Box

        val current = openId?.let { id -> data.notes.firstOrNull { it.id == id } }
        LaunchedEffect(openId, current == null) {
            if (openId != null && current == null) openId = null
        }

        if (showHelp) {
            HelpScreen(onBack = { closeHelp() })
        } else if (showSettings) {
            SettingsScreen(settings = settings, vm = vm, onBack = { showSettings = false })
        } else if (drawingFor != null) {
            val noteId = drawingFor!!
            val oldImage = data.notes.firstOrNull { it.id == noteId }?.images?.firstOrNull { it.id == drawingImageId }
            // the strokes (if any) and, for a mark-up, the photo underneath
            val loaded by produceState<Triple<Boolean, Drawing?, android.graphics.Bitmap?>>(Triple(false, null, null), noteId, drawingImageId) {
                val d = oldImage?.let { vm.startDrawing(it) }
                val photo = d?.background?.let { vm.images.loadFull(it) }
                value = Triple(true, d, photo)
            }
            if (loaded.first) {
                DrawingScreen(initial = loaded.second, background = loaded.third) { d ->
                    if (d != null) vm.saveDrawing(noteId, oldImage, d)
                    drawingFor = null
                    drawingImageId = null
                }
            }
        } else if (current != null) {
            EditorScreen(
                note = current,
                allLabels = data.labels,
                settings = settings,
                vm = vm,
                snackbar = snackbar,
                startAction = startAction,
                onStartActionDone = { startAction = null },
                onOpenDrawing = { img ->
                    drawingFor = current.id
                    drawingImageId = img?.id
                },
                onClose = { reason ->
                    val id = current.id
                    openId = null
                    when (reason) {
                        CloseReason.Back ->
                            if (vm.discardIfEmpty(id)) message(context.getString(R.string.empty_discarded))
                        CloseReason.Trashed ->
                            message(context.getString(R.string.note_trashed)) { vm.restore(id) }
                        CloseReason.Archived ->
                            message(context.getString(R.string.note_archived)) { vm.setArchived(id, false) }
                    }
                },
            )
        } else {
            HomeScreen(
                data = data,
                vm = vm,
                snackbar = snackbar,
                onOpen = { openId = it },
                onCreate = { kind, label ->
                    val id = vm.createNote(kind == "list", label)
                    openId = id
                    when (kind) {
                        "camera", "gallery" -> startAction = kind
                        "draw" -> { drawingFor = id; drawingImageId = null }
                    }
                },
                onOpenSettings = { showSettings = true },
                onOpenHelp = { showHelp = true },
                pdfStore = pdfStore,
                onOpenPdf = { uri, name, folder -> PdfViewerActivity.open(context, uri, name, folder) },
            )
        }
    }
}
