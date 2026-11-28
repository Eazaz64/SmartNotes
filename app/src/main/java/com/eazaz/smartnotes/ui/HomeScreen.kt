package com.eazaz.smartnotes.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import com.eazaz.smartnotes.NotesViewModel
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.data.AppData
import com.eazaz.smartnotes.data.Note
import com.eazaz.smartnotes.ui.theme.Ez
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val F_NOTES = "notes"
private const val F_ARCHIVE = "archive"
private const val F_TRASH = "trash"
private const val F_LABEL = "label:"

@Composable
fun HomeScreen(
    data: AppData,
    vm: NotesViewModel,
    snackbar: SnackbarHostState,
    onOpen: (Long) -> Unit,
    /** kind: "text", "list", "camera", "gallery" or "draw" */
    onCreate: (kind: String, label: String?) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelp: () -> Unit,
    pdfStore: com.eazaz.smartnotes.data.PdfStore,
    onOpenPdf: (uri: android.net.Uri, name: String, folder: String) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf("notes") }
    val ez = Ez.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var filter by rememberSaveable { mutableStateOf(F_NOTES) }
    var query by rememberSaveable { mutableStateOf("") }
    var showLabelEditor by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    var showEmptyTrash by remember { mutableStateOf(false) }
    var trashDialogNote by remember { mutableStateOf<Note?>(null) }
    var showImageMenu by remember { mutableStateOf(false) }

    val currentLabel = if (filter.startsWith(F_LABEL)) filter.removePrefix(F_LABEL) else null
    LaunchedEffect(currentLabel, data.labels) {
        if (currentLabel != null && currentLabel !in data.labels) filter = F_NOTES
    }

    BackHandler(enabled = drawerState.isOpen || filter != F_NOTES || query.isNotEmpty() || tab == "pdfs") {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            tab == "pdfs" -> tab = "notes"
            query.isNotEmpty() -> query = ""
            else -> filter = F_NOTES
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val ok = vm.exportBackup(uri)
            snackbar.showSnackbar(context.getString(if (ok) R.string.backup_done else R.string.restore_failed))
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val n = vm.importBackup(uri)
            snackbar.showSnackbar(
                if (n >= 0) context.getString(R.string.restore_done, n) else context.getString(R.string.restore_failed),
            )
        }
    }

    fun select(f: String) {
        filter = f
        query = ""
        scope.launch { drawerState.close() }
    }

    val visible = data.notes.filter { n ->
        when {
            filter == F_TRASH -> n.isTrashed
            n.isTrashed -> false
            filter == F_ARCHIVE -> n.archived
            currentLabel != null -> currentLabel in n.labels && !n.archived
            query.isNotBlank() -> true
            else -> !n.archived
        } && n.matches(query)
    }.sortedByDescending { it.updated }

    val inNotes = filter == F_NOTES || currentLabel != null
    val pinned = if (inNotes) visible.filter { it.pinned } else emptyList()
    val others = visible - pinned.toSet()
    val heading = when {
        filter == F_ARCHIVE -> stringResource(R.string.archive)
        filter == F_TRASH -> stringResource(R.string.trash)
        currentLabel != null -> currentLabel
        else -> stringResource(R.string.my_notes)
    }

    val topHeader: @Composable () -> Unit = {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            ) {
                RoundIconButton(Icons.Outlined.Menu, stringResource(R.string.menu)) {
                    scope.launch { drawerState.open() }
                }
                Spacer(Modifier.weight(1f))
                RoundIconButton(Icons.Outlined.HelpOutline, stringResource(R.string.how_to_use), onOpenHelp)
            }
            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.app_name).uppercase(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp,
                color = ez.muted,
            )
            Text(
                if (tab == "pdfs") stringResource(R.string.pdfs) else heading,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (filter == F_NOTES || tab == "pdfs") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 14.dp).fillMaxWidth().background(ez.soft, RoundedCornerShape(14.dp)).padding(4.dp),
                ) {
                    listOf("notes" to R.string.notes, "pdfs" to R.string.pdfs).forEach { (k, label) ->
                        val sel = tab == k
                        Surface(
                            onClick = { tab = k; query = "" },
                            shape = RoundedCornerShape(11.dp),
                            color = if (sel) ez.ink else androidx.compose.ui.graphics.Color.Transparent,
                            contentColor = if (sel) ez.onInk else ez.ink,
                            modifier = Modifier.weight(1f).height(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(stringResource(label), fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = ez.ground) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 16.dp),
                    )
                    DrawerItem(Icons.Outlined.Lightbulb, stringResource(R.string.notes), filter == F_NOTES) { select(F_NOTES) }
                    DrawerItem(Icons.Outlined.Archive, stringResource(R.string.archive), filter == F_ARCHIVE) { select(F_ARCHIVE) }
                    DrawerItem(Icons.Outlined.Delete, stringResource(R.string.trash), filter == F_TRASH) { select(F_TRASH) }
                    DrawerItem(Icons.Outlined.Edit, stringResource(R.string.edit_labels), false) {
                        showLabelEditor = true
                        scope.launch { drawerState.close() }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = ez.line)
                    DrawerItem(Icons.Outlined.HelpOutline, stringResource(R.string.how_to_use), false) {
                        scope.launch { drawerState.close() }
                        onOpenHelp()
                    }
                    DrawerItem(Icons.Outlined.Calculate, stringResource(R.string.calculation), false) {
                        scope.launch { drawerState.close() }
                        onOpenSettings()
                    }
                    DrawerItem(Icons.Outlined.Language, stringResource(R.string.language), false) {
                        showLanguage = true
                        scope.launch { drawerState.close() }
                    }
                    DrawerItem(Icons.Outlined.Backup, stringResource(R.string.backup), false) {
                        scope.launch { drawerState.close() }
                        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                        backupLauncher.launch("EZSmartNotes-backup-$stamp.zip")
                    }
                    DrawerItem(Icons.Outlined.Restore, stringResource(R.string.restore_backup), false) {
                        scope.launch { drawerState.close() }
                        restoreLauncher.launch(arrayOf("*/*"))
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
          if (tab == "pdfs") {
            PdfsTab(pdfStore, header = { topHeader() }, onOpen = onOpenPdf)
          } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
                verticalItemSpacing = 10.dp,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
            ) {
                item(span = StaggeredGridItemSpan.FullLine, key = "header") {
                    Column {
                        topHeader()
                        Spacer(Modifier.height(14.dp))
                        SearchField(query) { query = it }
                        if (inNotes && data.labels.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()),
                            ) {
                                Chip(stringResource(R.string.all), filter == F_NOTES) { filter = F_NOTES }
                                data.labels.forEach { l -> Chip(l, filter == F_LABEL + l) { filter = F_LABEL + l } }
                            }
                        }
                        if (filter == F_TRASH && visible.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                                Text(
                                    stringResource(R.string.trash_info),
                                    fontSize = 12.sp,
                                    color = ez.muted,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showEmptyTrash = true }) { Text(stringResource(R.string.empty_trash_btn)) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (pinned.isNotEmpty()) {
                    item(span = StaggeredGridItemSpan.FullLine, key = "pinnedH") { SectionHeader(stringResource(R.string.pinned)) }
                    items(pinned, key = { it.id }) { n -> NoteCard(n, vm.images) { onOpen(n.id) } }
                    if (others.isNotEmpty()) {
                        item(span = StaggeredGridItemSpan.FullLine, key = "othersH") { SectionHeader(stringResource(R.string.others)) }
                    }
                }
                items(others, key = { it.id }) { n ->
                    NoteCard(n, vm.images) { if (n.isTrashed) trashDialogNote = n else onOpen(n.id) }
                }
                if (visible.isEmpty()) {
                    item(span = StaggeredGridItemSpan.FullLine, key = "empty") {
                        val msg = when {
                            query.isNotBlank() -> R.string.empty_search
                            filter == F_ARCHIVE -> R.string.empty_archive
                            filter == F_TRASH -> R.string.empty_trash
                            currentLabel != null -> R.string.empty_label
                            else -> R.string.empty_notes
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                        ) {
                            Icon(Icons.Outlined.Lightbulb, null, Modifier.size(72.dp), tint = ez.chipLine)
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(msg), color = ez.muted)
                            if (filter == F_NOTES && query.isBlank()) {
                                TextButton(onClick = onOpenHelp) { Text(stringResource(R.string.how_to_use)) }
                            }
                        }
                    }
                }
            }

          }

            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SnackbarHost(snackbar)
                if (inNotes && tab == "notes") {
                    Surface(shape = RoundedCornerShape(32.dp), color = ez.ink, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp, end = 8.dp)) {
                            IconButton(onClick = { onCreate("list", currentLabel) }) {
                                Icon(Icons.Outlined.CheckBox, stringResource(R.string.new_list), tint = ez.onInk)
                            }
                            Box {
                                IconButton(onClick = { showImageMenu = true }) {
                                    Icon(Icons.Outlined.Image, stringResource(R.string.new_image_note), tint = ez.onInk)
                                }
                                DropdownMenu(expanded = showImageMenu, onDismissRequest = { showImageMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.take_photo)) },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) },
                                        onClick = { showImageMenu = false; onCreate("camera", currentLabel) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.choose_image)) },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) },
                                        onClick = { showImageMenu = false; onCreate("gallery", currentLabel) },
                                    )
                                }
                            }
                            IconButton(onClick = { onCreate("draw", currentLabel) }) {
                                Icon(Icons.Outlined.Draw, stringResource(R.string.new_drawing), tint = ez.onInk)
                            }
                            Spacer(Modifier.weight(1f))
                            Surface(
                                onClick = { onCreate("text", currentLabel) },
                                shape = RoundedCornerShape(24.dp),
                                color = ez.surface,
                                contentColor = ez.ink,
                                modifier = Modifier.height(48.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                                    Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.new_note), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLabelEditor) LabelEditorDialog(data.labels, vm) { showLabelEditor = false }
    if (showLanguage) LanguageDialog { showLanguage = false }
    if (showEmptyTrash) {
        AlertDialog(
            onDismissRequest = { showEmptyTrash = false },
            text = { Text(stringResource(R.string.empty_trash_confirm)) },
            confirmButton = {
                TextButton(onClick = { vm.emptyTrash(); showEmptyTrash = false }) { Text(stringResource(R.string.delete_forever)) }
            },
            dismissButton = { TextButton(onClick = { showEmptyTrash = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    trashDialogNote?.let { n ->
        AlertDialog(
            onDismissRequest = { trashDialogNote = null },
            title = { Text(stringResource(R.string.trashed_note)) },
            text = { Text(n.title.ifBlank { n.content.take(80) }) },
            confirmButton = {
                TextButton(onClick = { vm.restore(n.id); trashDialogNote = null }) {
                    Icon(Icons.Outlined.RestoreFromTrash, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.restore))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.deleteForever(n.id); trashDialogNote = null }) {
                    Icon(Icons.Outlined.DeleteForever, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.delete_forever))
                }
            },
        )
    }
}

@Composable
fun RoundIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val ez = Ez.colors
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = ez.surface,
        border = BorderStroke(1.dp, ez.line),
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, description, tint = ez.ink, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val ez = Ez.colors
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = ez.surface,
        border = BorderStroke(1.dp, ez.line),
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            Icon(Icons.Outlined.Search, null, tint = ez.muted, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(stringResource(R.string.search_hint), color = ez.muted, fontSize = 15.sp)
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ez.ink, fontSize = 15.sp),
                    cursorBrush = SolidColor(ez.ink),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear), tint = ez.muted) }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val ez = Ez.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(17.dp),
        color = if (selected) ez.ink else ez.ground,
        contentColor = if (selected) ez.onInk else ez.ink,
        border = if (selected) null else BorderStroke(1.dp, ez.chipLine),
        modifier = Modifier.height(34.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 15.dp)) {
            Text(text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.7.sp,
        color = Ez.colors.muted,
        modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun DrawerItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val ez = Ez.colors
    NavigationDrawerItem(
        icon = { Icon(icon, null) },
        label = { Text(label) },
        selected = selected,
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = ez.ink,
            selectedIconColor = ez.onInk,
            selectedTextColor = ez.onInk,
            unselectedContainerColor = ez.ground,
        ),
    )
}

@Composable
private fun LabelEditorDialog(labels: List<String>, vm: NotesViewModel, onDismiss: () -> Unit) {
    var newLabel by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_labels)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = newLabel,
                    onValueChange = { newLabel = it },
                    placeholder = { Text(stringResource(R.string.create_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { vm.addLabel(newLabel); newLabel = "" }),
                    trailingIcon = {
                        IconButton(onClick = { vm.addLabel(newLabel); newLabel = "" }) { Icon(Icons.Filled.Add, stringResource(R.string.add)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                labels.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Label, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(l, Modifier.weight(1f))
                        IconButton(onClick = { vm.deleteLabel(l) }) {
                            Icon(Icons.Outlined.Delete, stringResource(R.string.delete_label))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun LanguageDialog(onDismiss: () -> Unit) {
    val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val options = listOf("" to stringResource(R.string.lang_system), "en" to "English", "bn" to "বাংলা")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column {
                options.forEach { (tag, name) ->
                    val selected = if (tag.isEmpty()) current.isEmpty() else current.startsWith(tag)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                AppCompatDelegate.setApplicationLocales(
                                    if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList()
                                    else LocaleListCompat.forLanguageTags(tag),
                                )
                            }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
