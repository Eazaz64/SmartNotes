package com.eazaz.smartnotes.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.data.PdfEntry
import com.eazaz.smartnotes.data.PdfStore
import com.eazaz.smartnotes.ui.theme.Ez
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * The PDFs tab: recent PDFs, the folders the user added, and browsing inside them.
 * [header] draws the shared Home header (menu, title, Notes|PDFs switch).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfsTab(store: PdfStore, header: @Composable () -> Unit, onOpen: (uri: Uri, name: String, folder: String) -> Unit) {
    val ez = Ez.colors
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    // folders opened, as (uri, name); empty = the top level
    var pathUris by rememberSaveable { mutableStateOf(listOf<String>()) }
    var pathNames by rememberSaveable { mutableStateOf(listOf<String>()) }
    var removeFolder by remember { mutableStateOf<Uri?>(null) }

    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { store.addFolder(uri); refresh++ }
    }

    BackHandler(enabled = pathUris.isNotEmpty()) {
        pathUris = pathUris.dropLast(1); pathNames = pathNames.dropLast(1)
    }

    fun openFolder(uri: Uri, name: String) {
        pathUris = pathUris + uri.toString(); pathNames = pathNames + name
    }

    val folderUri = pathUris.lastOrNull()?.let(Uri::parse)
    val entries by produceState<List<PdfEntry>?>(null, folderUri, refresh) {
        value = null
        value = folderUri?.let { store.list(it, isTree = true) } ?: emptyList()
    }
    val recents = remember(refresh, pathUris) { store.recents() }
    val folders = remember(refresh) { store.folders().map { it to store.folderName(it) } }

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item { header() }
        if (folderUri == null) {
            if (recents.isNotEmpty()) {
                item { PdfSection(stringResource(R.string.recent)) }
                item {
                    PdfCard {
                        recents.take(6).forEachIndexed { i, r ->
                            if (i > 0) HorizontalDivider(color = ez.soft)
                            PdfRow(
                                r.name,
                                listOf(r.folder, stringResource(R.string.page_n, r.page + 1)).filter { it.isNotBlank() }.joinToString(" · "),
                            ) { onOpen(Uri.parse(r.uri), r.name, r.folder) }
                        }
                    }
                }
            }
            item { PdfSection(stringResource(R.string.your_folders)) }
            if (folders.isEmpty()) {
                item {
                    Text(stringResource(R.string.no_folders), color = ez.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
                }
            } else item {
                PdfCard {
                    folders.forEachIndexed { i, (uri, name) ->
                        if (i > 0) HorizontalDivider(color = ez.soft)
                        FolderRow(name, stringResource(R.string.long_press_remove), onLongClick = { removeFolder = uri }) { openFolder(uri, name) }
                    }
                }
            }
            if (com.eazaz.smartnotes.CrashLog.googleViewerSupported() && com.eazaz.smartnotes.CrashLog.pdfEditorCrashed(context)) item {
                var reset by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(top = 18.dp).background(ez.surface, RoundedCornerShape(18.dp)).padding(16.dp)) {
                    Text(stringResource(R.string.pdf_plain_info), fontSize = 13.sp, color = ez.muted)
                    TextButton(onClick = { com.eazaz.smartnotes.CrashLog.resetPdfEditor(context); reset = true }, enabled = !reset) {
                        Text(stringResource(if (reset) R.string.pdf_annotate_on else R.string.pdf_try_annotate), color = ez.ink)
                    }
                }
            }
            item {
                Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
                    Surface(
                        onClick = { addFolder.launch(null) },
                        shape = RoundedCornerShape(26.dp),
                        color = ez.ink,
                        contentColor = ez.onInk,
                        modifier = Modifier.height(52.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 22.dp)) {
                            Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.add_folder), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
                    IconButton(onClick = { pathUris = pathUris.dropLast(1); pathNames = pathNames.dropLast(1) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = ez.ink)
                    }
                    Text(
                        pathNames.dropLast(1).joinToString(" › ") + if (pathNames.size > 1) " ›" else "",
                        fontSize = 13.sp, color = ez.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(pathNames.last(), style = MaterialTheme.typography.headlineSmall, color = ez.ink, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            }
            val list = entries
            if (list == null) {
                item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ez.ink) } }
            } else if (list.isEmpty()) {
                item { Text(stringResource(R.string.no_pdfs_here), color = ez.muted, modifier = Modifier.padding(vertical = 12.dp)) }
            } else {
                val subFolders = list.filter { it.isFolder }
                val pdfs = list.filter { !it.isFolder }
                if (subFolders.isNotEmpty()) item {
                    PdfCard {
                        subFolders.forEachIndexed { i, e ->
                            if (i > 0) HorizontalDivider(color = ez.soft)
                            FolderRow(e.name, stringResource(R.string.folder)) { openFolder(e.uri, e.name) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (pdfs.isNotEmpty()) item {
                    PdfCard {
                        pdfs.forEachIndexed { i, e ->
                            if (i > 0) HorizontalDivider(color = ez.soft)
                            val meta = DateUtils.formatDateTime(context, e.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) +
                                " · " + Formatter.formatShortFileSize(context, e.size)
                            PdfRow(e.name, meta) { onOpen(e.uri, e.name, pathNames.last()) }
                        }
                    }
                }
            }
        }
    }

    removeFolder?.let { uri ->
        AlertDialog(
            onDismissRequest = { removeFolder = null },
            containerColor = ez.surface,
            text = { Text(stringResource(R.string.remove_folder_q)) },
            confirmButton = {
                TextButton(onClick = { store.removeFolder(uri); removeFolder = null; refresh++ }) { Text(stringResource(R.string.remove), color = ez.ink) }
            },
            dismissButton = { TextButton(onClick = { removeFolder = null }) { Text(stringResource(R.string.cancel), color = ez.ink) } },
        )
    }
}

@Composable
private fun PdfSection(text: String) {
    Text(
        text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.7.sp, color = Ez.colors.muted,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp, start = 2.dp),
    )
}

@Composable
private fun PdfCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Ez.colors.surface, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 2.dp)) {
        content()
    }
}

@Composable
private fun PdfRow(name: String, meta: String, onClick: () -> Unit) {
    val ez = Ez.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
    ) {
        Box(
            Modifier.size(width = 40.dp, height = 48.dp).background(ez.ground, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.PictureAsPdf, null, tint = Color(0xFFDC2626), modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = ez.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta.isNotBlank()) Text(meta, fontSize = 12.sp, color = ez.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderRow(name: String, meta: String, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val ez = Ez.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(vertical = 10.dp),
    ) {
        Box(
            Modifier.size(40.dp).background(if (ez.dark) Color(0xFF2F3A2C) else Color(0xFFDDE3D3), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Folder, null, tint = ez.ink, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = ez.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, fontSize = 12.sp, color = ez.muted, maxLines = 1)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = ez.muted)
    }
}
