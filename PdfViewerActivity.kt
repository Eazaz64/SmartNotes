package com.eazaz.smartnotes

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.lifecycleScope
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfWriteHandle
import androidx.pdf.ink.EditablePdfViewerFragment
import androidx.pdf.viewer.fragment.PdfViewerFragment
import com.eazaz.smartnotes.data.PdfStore
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.SmartNotesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * PDF reader and annotator on phones that support Google's Jetpack PDF viewer
 * (others are sent to [PdfReaderActivity], the built-in reader):
 * smooth continuous scrolling, pinch zoom, text selection & copy, search,
 * and pen / highlighter / eraser / undo on any page (the ✎ button at the bottom).
 * ✓ saves the marks into the same PDF (or a copy when Android doesn't allow changing it).
 */
@OptIn(ExperimentalPdfApi::class)
class PdfViewerActivity : AppCompatActivity() {

    private lateinit var uri: Uri
    private var name = "PDF"
    private var folder = ""
    private val store by lazy { PdfStore(this) }

    private var saving by mutableStateOf(false)
    private var askSave by mutableStateOf(false)
    private var afterSave: (() -> Unit)? = null
    private var pendingFile: File? = null

    /** The viewer on screen (annotating or plain). */
    private val viewer: PdfViewerFragment?
        get() = supportFragmentManager.findFragmentById(CONTAINER_ID) as? PdfViewerFragment

    /** The annotating viewer, or null when the plain one is used. */
    private val fragment: EzPdfFragment?
        get() = viewer as? EzPdfFragment

    private val canAnnotate = true

    /** For PDFs we may not change: the user picks where to save a copy. */
    private val saveCopy = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { target ->
        val file = pendingFile
        pendingFile = null
        if (target != null && file != null) lifecycleScope.launch {
            val ok = copyTo(file, target)
            toast(if (ok) R.string.pdf_saved_copy else R.string.pdf_open_failed)
            finishSave()
        } else {
            saving = false
            afterSave = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        val data = intent.data
        if (data == null) { finish(); return }
        uri = data
        name = intent.getStringExtra(EXTRA_NAME) ?: DocumentFile.fromSingleUri(this, uri)?.name ?: "PDF"
        folder = intent.getStringExtra(EXTRA_FOLDER) ?: ""
        if (!CrashLog.useGoogleViewer(this)) {
            // Google's viewer can't run on this phone: use the built-in reader
            startActivity(PdfReaderActivity.launchIntent(this, uri, name, folder))
            finish()
            return
        }
        enableEdgeToEdge()
        store.touch(uri, name, 0, folder)

        // ---------- layout: our top bar + the PDF viewer
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = ComposeView(this).apply { setContent { SmartNotesTheme { TopBar() } } }
        val container = FragmentContainerView(this).apply { id = CONTAINER_ID }
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            bar.setPadding(0, bars.top, 0, 0)
            insets
        }

        if (savedInstanceState == null) {
            val f = EzPdfFragment()
            CrashLog.setInPdfEditor(this, true)
            CrashLog.setOpening(this, true)
            supportFragmentManager.beginTransaction().replace(CONTAINER_ID, f).commitNow()
            f.documentUri = uri
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val v = viewer
                val f = fragment
                when {
                    v == null -> finish()
                    v.isTextSearchActive -> v.isTextSearchActive = false
                    f != null && f.hasUnsavedChanges -> askSave = true
                    f != null && f.isEditModeEnabled -> f.isEditModeEnabled = false
                    else -> finish()
                }
            }
        })
    }

    @androidx.compose.runtime.Composable
    private fun TopBar() {
        val ez = Ez.colors
        Column(Modifier.fillMaxWidth().background(ez.ground)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = ez.ink)
                }
                Column(Modifier.weight(1f)) {
                    Text(name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ez.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (folder.isNotBlank()) Text(folder, fontSize = 12.sp, color = ez.muted, maxLines = 1)
                }
                IconButton(onClick = { viewer?.let { it.isTextSearchActive = !it.isTextSearchActive } }) {
                    Icon(Icons.Outlined.Search, stringResource(R.string.search_hint), tint = ez.ink)
                }
                IconButton(onClick = { share() }) { Icon(Icons.Outlined.Share, stringResource(R.string.share), tint = ez.ink) }
                if (saving) {
                    CircularProgressIndicator(color = ez.ink, strokeWidth = 2.dp, modifier = Modifier.padding(12.dp).padding(2.dp))
                } else if (canAnnotate) {
                    IconButton(onClick = { save { } }) { Icon(Icons.Filled.Check, stringResource(R.string.save), tint = ez.ink) }
                }
            }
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

    override fun onStop() {
        super.onStop()
        // left the viewer normally: a later crash elsewhere is not the annotation viewer's fault
        if (isFinishing) { CrashLog.setInPdfEditor(this, false); CrashLog.setOpening(this, false) }
    }

    override fun onResume() {
        super.onResume()
        if (canAnnotate) CrashLog.setInPdfEditor(this, true)
        // still running a few seconds after opening: Google's viewer works on this phone
        lifecycleScope.launch {
            kotlinx.coroutines.delay(4000)
            CrashLog.setOpening(this@PdfViewerActivity, false)
        }
    }

    override fun onPause() {
        super.onPause()
        CrashLog.setInPdfEditor(this, false)
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.share))) }
    }

    /** Applies the marks to the document; [then] runs once they are written. */
    private fun save(then: () -> Unit) {
        val f = fragment ?: return then()
        if (!f.hasUnsavedChanges) {
            toast(R.string.nothing_to_save)
            then()
            return
        }
        if (f.isApplyEditsInProgress) return
        saving = true
        afterSave = then
        runCatching { f.applyDraftEdits() }.onFailure { onApplyFailed(it) }
    }

    /** Called by the fragment with the edited PDF. */
    fun onApplied(handle: PdfWriteHandle) {
        lifecycleScope.launch {
            val tmp = File(cacheDir, "pdf_save.pdf")
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    ParcelFileDescriptor.open(
                        tmp,
                        ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE,
                    ).use { handle.writeTo(it) }
                    true
                }.getOrDefault(false).also { runCatching { handle.close() } }
            }
            if (!written) { onApplyFailed(null); return@launch }
            if (store.canWrite(uri)) {
                val ok = copyTo(tmp, uri)
                toast(if (ok) R.string.pdf_saved else R.string.pdf_open_failed)
                finishSave()
            } else {
                // opened from another app: Android only lets us save a copy
                toast(R.string.pdf_read_only)
                pendingFile = tmp
                saveCopy.launch(name.removeSuffix(".pdf").removeSuffix(".PDF") + " (annotated).pdf")
            }
        }
    }

    fun onApplyFailed(error: Throwable?) {
        saving = false
        afterSave = null
        Toast.makeText(this, getString(R.string.pdf_save_failed, error?.message ?: "?"), Toast.LENGTH_LONG).show()
    }

    private fun finishSave() {
        saving = false
        val then = afterSave
        afterSave = null
        if (then != null) {
            then()
            // reopen so the viewer shows the saved file (unless we are leaving)
            if (!isFinishing) {
                startActivity(intent)
                finish()
                overridePendingTransitionCompat()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun overridePendingTransitionCompat() = overridePendingTransition(0, 0)

    private suspend fun copyTo(file: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            contentResolver.openOutputStream(target, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            true
        }.getOrDefault(false)
    }

    private fun toast(res: Int) = Toast.makeText(this, getString(res), Toast.LENGTH_SHORT).show()

    companion object {
        private val CONTAINER_ID = R.id.pdf_container
        private const val EXTRA_NAME = "name"
        private const val EXTRA_FOLDER = "folder"

        /** Opens a PDF in Google's viewer where it works, otherwise in the built-in reader. */
        fun open(context: Context, uri: Uri, name: String, folder: String) {
            if (!CrashLog.useGoogleViewer(context)) {
                context.startActivity(PdfReaderActivity.launchIntent(context, uri, name, folder))
                return
            }
            context.startActivity(
                Intent(context, PdfViewerActivity::class.java)
                    .setData(uri)
                    .putExtra(EXTRA_NAME, name)
                    .putExtra(EXTRA_FOLDER, folder)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION),
            )
        }
    }
}

/** Google's editable PDF viewer, reporting saves back to the activity. */
@OptIn(ExperimentalPdfApi::class)
class EzPdfFragment : EditablePdfViewerFragment() {
    override fun onApplyEditsSuccess(handle: PdfWriteHandle) {
        (activity as? PdfViewerActivity)?.onApplied(handle) ?: runCatching { handle.close() }
    }

    override fun onApplyEditsFailed(error: Throwable) {
        (activity as? PdfViewerActivity)?.onApplyFailed(error)
    }

    override fun onLoadDocumentError(error: Throwable) {
        super.onLoadDocumentError(error)
        context?.let {
            CrashLog.setOpening(it, false)
            Toast.makeText(it, it.getString(R.string.pdf_open_failed), Toast.LENGTH_LONG).show()
        }
    }
}
