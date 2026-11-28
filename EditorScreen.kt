package com.eazaz.smartnotes.ui

import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import com.eazaz.smartnotes.data.NoteImage
import kotlinx.coroutines.launch
import java.io.File
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FormatColorReset
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eazaz.smartnotes.NotesViewModel
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.calc.CalcEngine
import com.eazaz.smartnotes.data.CalcSettings
import com.eazaz.smartnotes.data.CheckItem
import com.eazaz.smartnotes.data.Note
import com.eazaz.smartnotes.share.NoteSharer
import com.eazaz.smartnotes.ui.theme.DarkEz
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.NoteColors
import com.eazaz.smartnotes.ui.theme.NoteFont

enum class CloseReason { Back, Trashed, Archived }

/** Runs auto-calculation on a single-line field (checklist item). */
private fun calcValue(old: TextFieldValue, new: TextFieldValue, enabled: Boolean): TextFieldValue {
    if (!enabled || new.text == old.text) return new
    val out = CalcEngine.process(new.text, new.selection.end, new.text.length < old.text.length)
    return if (out.text != new.text) TextFieldValue(out.text, TextRange(out.cursor)) else new
}

/** Puts {@code s} at the cursor. */
private fun TextFieldValue.insert(s: String): TextFieldValue {
    val a = selection.min
    val b = selection.max
    return TextFieldValue(text.replaceRange(a, b, s), TextRange(a + s.length))
}

private const val TARGET_CONTENT = -1L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    note: Note,
    allLabels: List<String>,
    settings: CalcSettings,
    vm: NotesViewModel,
    snackbar: SnackbarHostState,
    startAction: String?,
    onStartActionDone: () -> Unit,
    onOpenDrawing: (NoteImage?) -> Unit,
    onClose: (CloseReason) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAddMenu by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<NoteImage?>(null) }
    var grabbing by remember { mutableStateOf(false) }

    // ---------- pictures: gallery and camera
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) vm.addImages(note.id, uris)
    }
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri?.let(Uri::parse)
        if (ok && u != null) vm.addImages(note.id, listOf(u))
    }
    fun pickImages() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun takePhoto() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
        cameraUri = u.toString()
        runCatching { camera.launch(u) }
    }
    LaunchedEffect(note.id) {
        when (startAction) {
            "camera" -> takePhoto()
            "gallery" -> pickImages()
        }
        onStartActionDone()
    }
    val focusManager = LocalFocusManager.current
    val ez = Ez.colors
    val bg = NoteColors.of(note.color)
    val fg = NoteColors.contentOf(note.color)
    val muted = NoteColors.mutedOf(note.color)
    val inkNote = note.color == NoteColors.INK && !ez.dark
    val refs = if (inkNote) DarkEz.refs else ez.refs
    val counted = if (inkNote) ez.yellow else ez.counted
    val activeBg = if (inkNote) Color(0xFF2E2A1C) else ez.activeLine

    var title by remember(note.id) { mutableStateOf(TextFieldValue(note.title, TextRange(note.title.length))) }
    var content by remember(note.id) { mutableStateOf(TextFieldValue(note.content, TextRange(note.content.length))) }
    var focusItemId by remember(note.id) { mutableStateOf<Long?>(null) }
    var showColors by remember { mutableStateOf(false) }
    var showLabels by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }
    val contentFocus = remember { FocusRequester() }
    var contentFocused by remember { mutableStateOf(false) }
    var pickLine by remember(note.id) { mutableStateOf<Int?>(null) }
    var picked by remember(note.id) { mutableStateOf(listOf<Pair<Int, Int>>()) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // Which field the symbol bar types into: TARGET_CONTENT, a checklist item id, or null (title).
    var symbolTarget by remember { mutableStateOf<Long?>(null) }
    var pendingInsert by remember { mutableStateOf<Pair<Long, String>?>(null) }

    val mode = settings.modeFor(note)
    val cfg = remember(settings) { settings.toConfig() }
    val excludedSet = remember(note.excluded) { note.excluded.toSet() }

    fun recalc(text: String, cursor: Int, protect: Boolean, excl: Set<String> = excludedSet) =
        CalcEngine.process(text, cursor, protect, mode, cfg, excl)

    /** Recalculate the whole note now (after changing mode or what is left out). */
    fun recalcNow(newMode: CalcEngine.Mode, excl: Set<String>, base: Note) {
        if (base.isChecklist) {
            if (newMode != CalcEngine.Mode.OFF) {
                vm.updateNote(base.copy(items = base.items.map { it.copy(text = CalcEngine.processLine(it.text) ?: it.text) }))
            } else vm.updateNote(base)
            return
        }
        val out = CalcEngine.process(content.text, content.selection.end, false, newMode, cfg, excl)
        content = TextFieldValue(out.text, TextRange(out.cursor.coerceAtMost(out.text.length)))
        vm.updateNote(base.copy(content = out.text))
    }

    /** Every change to the note text goes through here (typing, symbol bar, taps in Manual mode). */
    fun onContentChange(v: TextFieldValue) {
        val old = content
        if (v.text == old.text) {
            val target = pickLine
            if (mode == CalcEngine.Mode.MANUAL && target != null && v.selection.collapsed) {
                val tok = CalcEngine.numberAt(v.text, v.selection.start)
                if (tok != null && CalcEngine.lineOf(v.text, tok[0]) != target) {
                    val out = CalcEngine.manualAppend(v.text, target, v.text.substring(tok[0], tok[1]))
                    val lineEnd = v.text.split("\n").take(target + 1).sumOf { it.length + 1 } - 1
                    val added = out.text.length - v.text.length
                    fun shift(p: Pair<Int, Int>) = if (p.first > lineEnd) (p.first + added) to (p.second + added) else p
                    picked = picked.map(::shift) + shift(tok[0] to tok[1])
                    content = TextFieldValue(out.text, TextRange(out.cursor))
                    vm.updateNote(note.copy(content = out.text))
                    return
                }
                if (CalcEngine.lineOf(v.text, v.selection.start) != target) pickLine = null
            }
            content = v
            return
        }
        val nv = if (mode == CalcEngine.Mode.OFF) v else {
            val out = recalc(v.text, v.selection.end, v.text.length < old.text.length)
            if (out.text != v.text) TextFieldValue(out.text, TextRange(out.cursor)) else v
        }
        content = nv
        if (nv.text != note.content) vm.updateNote(note.copy(content = nv.text))
        if (mode == CalcEngine.Mode.MANUAL) {
            val line = CalcEngine.lineOf(nv.text, nv.selection.end)
            pickLine = when {
                CalcEngine.isManualStart(nv.text, line) -> line
                pickLine == line && CalcEngine.isManualOpen(nv.text, line) -> line
                else -> null
            }
        }
    }

    LaunchedEffect(pickLine) { if (pickLine == null) picked = emptyList() }
    BackHandler { onClose(CloseReason.Back) }
    LaunchedEffect(note.content, note.isChecklist) {
        if (!note.isChecklist && content.text != note.content) {
            content = TextFieldValue(note.content, TextRange(note.content.length))
        }
    }
    LaunchedEffect(note.id) {
        if (note.isEmpty) {
            if (note.isChecklist) focusItemId = note.items.firstOrNull()?.id
            else runCatching { contentFocus.requestFocus() }
        }
    }

    // ---------- highlights (Excel-style)
    val highlights = remember(content.text, mode, cfg, excludedSet) {
        if (mode != CalcEngine.Mode.AUTO || note.isChecklist) emptyList<CalcEngine.Highlight>()
        else CalcEngine.process(content.text, 0, false, mode, cfg, excludedSet)
            .let { o -> if (o.text == content.text) o.highlights.toList() else emptyList() }
    }
    val activeLine = if (contentFocused && content.selection.collapsed) CalcEngine.lineOf(content.text, content.selection.start) else -1
    val visual = remember(highlights, activeLine, refs, counted, muted) {
        VisualTransformation { t ->
            TransformedText(
                buildAnnotatedString {
                    append(t)
                    highlights.forEach { h ->
                        if (h.end > t.length) return@forEach
                        val style = when {
                            h.excluded -> SpanStyle(color = muted, textDecoration = TextDecoration.LineThrough)
                            h.group == activeLine -> SpanStyle(color = refs[h.order % refs.size], fontWeight = FontWeight.SemiBold)
                            h.formula -> null
                            else -> SpanStyle(color = counted, fontWeight = FontWeight.SemiBold)
                        }
                        if (style != null) addStyle(style, h.start, h.end)
                    }
                },
                OffsetMapping.Identity,
            )
        }
    }
    val cursorHl = if (mode == CalcEngine.Mode.AUTO && content.selection.collapsed) {
        highlights.firstOrNull { !it.formula && content.selection.start in it.start..it.end }
    } else null

    val imeVisible = WindowInsets.isImeVisible
    val showSymbols = imeVisible && symbolTarget != null && mode != CalcEngine.Mode.OFF

    fun onSymbol(s: String) {
        val t = symbolTarget ?: return
        if (t == TARGET_CONTENT) onContentChange(content.insert(s)) else pendingInsert = t to s
    }

    Scaffold(
        containerColor = bg,
        contentColor = fg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().background(bg).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                IconButton(onClick = { onClose(CloseReason.Back) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = fg)
                }
                Spacer(Modifier.weight(1f))
                Box {
                    val manual = mode == CalcEngine.Mode.MANUAL
                    Surface(
                        onClick = { showModeMenu = true },
                        shape = RoundedCornerShape(17.dp),
                        color = if (manual) fg else Color.Transparent,
                        contentColor = if (manual) bg else if (mode == CalcEngine.Mode.OFF) muted else fg,
                        border = if (manual) null else BorderStroke(1.5.dp, if (mode == CalcEngine.Mode.OFF) muted else fg),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Icon(Icons.Outlined.Calculate, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(modeName(mode), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(16.dp))
                        }
                    }
                    DropdownMenu(expanded = showModeMenu, onDismissRequest = { showModeMenu = false }) {
                        Text(
                            stringResource(R.string.calc_mode),
                            fontSize = 12.sp,
                            color = ez.muted,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        listOf(
                            null to stringResource(R.string.mode_default, modeName(settings.defaultMode)),
                            "auto" to modeName(CalcEngine.Mode.AUTO),
                            "manual" to modeName(CalcEngine.Mode.MANUAL),
                            "off" to modeName(CalcEngine.Mode.OFF),
                        ).forEach { (k, name) ->
                            DropdownMenuItem(
                                text = { Text(name) },
                                trailingIcon = { if (note.calcMode == k) Icon(Icons.Filled.Check, null) },
                                onClick = {
                                    showModeMenu = false
                                    pickLine = null
                                    val updated = note.copy(calcMode = k)
                                    recalcNow(settings.modeFor(updated), excludedSet, updated)
                                },
                            )
                        }
                    }
                }
                IconButton(onClick = { vm.togglePin(note.id) }) {
                    Icon(
                        if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        stringResource(if (note.pinned) R.string.unpin else R.string.pin),
                        tint = fg,
                    )
                }
                Box {
                    IconButton(onClick = { showShare = true }) { Icon(Icons.Outlined.Share, stringResource(R.string.share), tint = fg) }
                    DropdownMenu(expanded = showShare, onDismissRequest = { showShare = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_image)) },
                            leadingIcon = { Icon(Icons.Outlined.Image, null) },
                            onClick = { showShare = false; NoteSharer.shareImage(context, note, vm.images) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_pdf)) },
                            leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                            onClick = { showShare = false; NoteSharer.sharePdf(context, note, vm.images) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_text)) },
                            leadingIcon = { Icon(Icons.Outlined.Notes, null) },
                            onClick = { showShare = false; NoteSharer.shareText(context, note) },
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column(Modifier.background(bg).navigationBarsPadding().imePadding()) {
                if (cursorHl != null) {
                    val num = content.text.substring(cursorHl.start, cursorHl.end.coerceAtMost(content.text.length))
                    Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.Center) {
                        Surface(
                            onClick = {
                                val newExcl = if (cursorHl.excluded) note.excluded - cursorHl.key else note.excluded + cursorHl.key
                                recalcNow(mode, newExcl.toSet(), note.copy(excluded = newExcl))
                            },
                            shape = RoundedCornerShape(24.dp),
                            color = ez.ink,
                            contentColor = ez.onInk,
                            modifier = Modifier.height(46.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                                Icon(if (cursorHl.excluded) Icons.Filled.Add else Icons.Filled.Close, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(if (cursorHl.excluded) R.string.add_back else R.string.remove_from_calc, num),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
                if (mode == CalcEngine.Mode.MANUAL && pickLine != null && !note.isChecklist) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().background(ez.ink).height(52.dp).padding(start = 18.dp, end = 8.dp),
                    ) {
                        Icon(Icons.Outlined.TouchApp, null, tint = ez.yellow, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.pick_numbers), color = ez.onInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Surface(
                            onClick = {
                                val line = pickLine
                                if (line != null) {
                                    val lines = content.text.split("\n").toMutableList()
                                    if (line < lines.size) {
                                        lines[line] = lines[line].trimEnd() + " ="
                                        val joined = lines.joinToString("\n")
                                        val endOfLine = lines.take(line + 1).sumOf { it.length + 1 } - 1
                                        val out = recalc(joined, endOfLine, false)
                                        content = TextFieldValue(out.text, TextRange(out.cursor))
                                        vm.updateNote(note.copy(content = out.text))
                                    }
                                }
                                pickLine = null
                            },
                            shape = RoundedCornerShape(19.dp),
                            color = ez.yellow,
                            contentColor = Color(0xFF151515),
                            modifier = Modifier.height(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 18.dp)) {
                                Text(stringResource(R.string.done_equals), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (showSymbols) {
                    SymbolBar(onSymbol = ::onSymbol, onTools = { focusManager.clearFocus() })
                } else {
                    HorizontalDivider(color = if (inkNote) Color(0xFF3A3A38) else ez.line)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp),
                    ) {
                        Box {
                            ToolButton(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.add_picture), fg) { showAddMenu = true }
                            DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.take_photo)) },
                                    leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) },
                                    onClick = { showAddMenu = false; takePhoto() },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.choose_image)) },
                                    leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) },
                                    onClick = { showAddMenu = false; pickImages() },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.drawing)) },
                                    leadingIcon = { Icon(Icons.Outlined.Draw, null) },
                                    onClick = { showAddMenu = false; onOpenDrawing(null) },
                                )
                            }
                        }
                        ToolButton(Icons.Outlined.Palette, stringResource(R.string.color), fg) { showColors = true }
                        ToolButton(
                            if (note.isChecklist) Icons.Outlined.Notes else Icons.Outlined.CheckBox,
                            stringResource(if (note.isChecklist) R.string.hide_checkboxes else R.string.show_checkboxes),
                            fg,
                        ) { vm.updateNote(note.toggleChecklist(vm::newId)) }
                        ToolButton(Icons.Outlined.Label, stringResource(R.string.labels), fg) { showLabels = true }
                        ToolButton(
                            if (note.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                            stringResource(if (note.archived) R.string.unarchive else R.string.archive_action),
                            fg,
                        ) {
                            val nowArchived = !note.archived
                            vm.setArchived(note.id, nowArchived)
                            onClose(if (nowArchived) CloseReason.Archived else CloseReason.Back)
                        }
                        Text(
                            stringResource(R.string.edited, DateUtils.formatDateTime(
                                context, note.updated,
                                DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
                            )),
                            fontSize = 12.sp,
                            color = muted,
                            maxLines = 1,
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        )
                        ToolButton(Icons.Outlined.Delete, stringResource(R.string.delete), fg) {
                            vm.trash(note.id)
                            onClose(CloseReason.Trashed)
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            if (note.images.isNotEmpty()) {
                NoteImagesGrid(note.images, vm.images, corner = 16.dp, maxSide = 1400) { viewing = it }
                Spacer(Modifier.height(16.dp))
            }
            Box {
                if (title.text.isEmpty()) {
                    Text(stringResource(R.string.title_hint), style = MaterialTheme.typography.headlineSmall, color = muted)
                }
                BasicTextField(
                    value = title,
                    onValueChange = { v ->
                        val clean = if (v.text.contains('\n')) v.copy(text = v.text.replace("\n", " ")) else v
                        title = clean
                        if (clean.text != note.title) vm.updateNote(note.copy(title = clean.text))
                    },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(color = fg),
                    cursorBrush = SolidColor(fg),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = {
                        if (note.isChecklist) focusItemId = note.items.firstOrNull { !it.checked }?.id
                        else runCatching { contentFocus.requestFocus() }
                    }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) symbolTarget = null },
                )
            }
            if (note.labels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    note.labels.forEach { LabelChip(it, onColor = fg) { showLabels = true } }
                }
            }
            Spacer(Modifier.height(16.dp))

            val textStyle = MaterialTheme.typography.bodyLarge.copy(color = fg)
            if (note.isChecklist) {
                ChecklistEditor(
                    note = note,
                    vm = vm,
                    textStyle = textStyle,
                    fg = fg,
                    bg = bg,
                    muted = muted,
                    autoCalc = mode != CalcEngine.Mode.OFF,
                    focusItemId = focusItemId,
                    onFocusHandled = { focusItemId = null },
                    onFocusItem = { focusItemId = it },
                    onItemFocused = { symbolTarget = it },
                    pendingInsert = pendingInsert,
                    onInsertDone = { pendingInsert = null },
                )
            } else {
                Box {
                    if (content.text.isEmpty()) Text(stringResource(R.string.note_hint), style = textStyle, color = muted)
                    BasicTextField(
                        value = content,
                        onValueChange = ::onContentChange,
                        textStyle = textStyle,
                        cursorBrush = SolidColor(fg),
                        visualTransformation = visual,
                        onTextLayout = { layout = it },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp)
                            .focusRequester(contentFocus)
                            .onFocusChanged {
                                contentFocused = it.isFocused
                                if (it.isFocused) symbolTarget = TARGET_CONTENT
                            }
                            .drawBehind {
                                val l = layout ?: return@drawBehind
                                val len = l.layoutInput.text.length
                                val padX = 10.dp.toPx()
                                // the line you are on
                                if (activeLine >= 0) {
                                    val lines = content.text.split("\n")
                                    if (activeLine < lines.size) {
                                        val s = lines.take(activeLine).sumOf { it.length + 1 }.coerceAtMost(len)
                                        val e = (s + lines[activeLine].length).coerceAtMost(len)
                                        val top = l.getLineTop(l.getLineForOffset(s))
                                        val bottom = l.getLineBottom(l.getLineForOffset(e))
                                        drawRoundRect(
                                            color = activeBg,
                                            topLeft = Offset(-padX, top),
                                            size = Size(size.width + 2 * padX, bottom - top),
                                            cornerRadius = CornerRadius(8.dp.toPx()),
                                        )
                                    }
                                }
                                fun box(s: Int, e: Int, color: Color, dashed: Boolean) {
                                    if (s < 0 || e > len || s >= e) return
                                    val r = l.getPathForRange(s, e).getBounds()
                                    val ix = 3.dp.toPx()
                                    val iy = 1.dp.toPx()
                                    val tl = Offset(r.left - ix, r.top + iy)
                                    val sz = Size(r.width + 2 * ix, r.height - 2 * iy)
                                    val cr = CornerRadius(4.dp.toPx())
                                    drawRoundRect(color.copy(alpha = 0.10f), tl, sz, cr)
                                    drawRoundRect(
                                        color, tl, sz, cr,
                                        style = Stroke(
                                            width = 2.dp.toPx(),
                                            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null,
                                        ),
                                    )
                                }
                                // Excel-style boxes around the numbers the current line uses
                                highlights.forEach { h ->
                                    if (h.group == activeLine && !h.formula && !h.excluded) box(h.start, h.end, refs[h.order % refs.size], false)
                                    else if (h.group == activeLine && h.excluded) box(h.start, h.end, muted, true)
                                }
                                // Manual mode: dashed boxes around tapped numbers
                                picked.forEachIndexed { i, p -> box(p.first, p.second, refs[i % refs.size], true) }
                            },
                    )
                }
            }

            if (note.isEmpty && mode != CalcEngine.Mode.OFF) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.calc_tip), fontSize = 12.sp, color = muted)
            }
            Spacer(Modifier.height(48.dp))
        }
    }

    // ---------- full-screen pictures
    viewing?.let { start ->
        ImageViewer(
            images = note.images,
            start = start,
            store = vm.images,
            busy = grabbing,
            onDismiss = { viewing = null },
            onDelete = { img ->
                vm.removeImage(note.id, img)
                if (note.images.size <= 1) viewing = null
                else viewing = note.images.firstOrNull { it.id != img.id }
            },
            onGrabText = { img ->
                scope.launch {
                    grabbing = true
                    val n = vm.grabText(note.id, img)
                    grabbing = false
                    viewing = null
                    snackbar.showSnackbar(
                        when {
                            n > 0 -> context.getString(R.string.text_added, n)
                            n == 0 -> context.getString(R.string.no_text_found)
                            else -> context.getString(R.string.text_failed)
                        },
                    )
                }
            },
            onMarkup = { img -> viewing = null; onOpenDrawing(img) },
        )
    }

    // ---------- colour picker
    if (showColors) {
        ModalBottomSheet(onDismissRequest = { showColors = false }, containerColor = ez.surface) {
            Text(
                stringResource(R.string.color),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 24.dp, bottom = 14.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 36.dp),
            ) {
                repeat(NoteColors.count) { i ->
                    val selected = note.color == i || (i == 0 && note.color !in 0 until NoteColors.count)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(NoteColors.of(i))
                            .border(if (selected) 2.5.dp else 1.dp, if (selected) ez.ink else ez.line, CircleShape)
                            .clickable { vm.updateNote(note.copy(color = i)) },
                    ) {
                        when {
                            selected -> Icon(Icons.Filled.Check, null, tint = NoteColors.contentOf(i))
                            i == 0 -> Icon(Icons.Outlined.FormatColorReset, null, tint = ez.muted)
                        }
                    }
                }
            }
        }
    }

    // ---------- labels
    if (showLabels) {
        var newLabel by remember { mutableStateOf("") }
        fun addNew() {
            val clean = newLabel.trim()
            if (clean.isEmpty()) return
            val name = allLabels.firstOrNull { it.equals(clean, true) } ?: clean
            vm.addLabel(name)
            if (name !in note.labels) vm.toggleLabel(note.id, name)
            newLabel = ""
        }
        AlertDialog(
            onDismissRequest = { showLabels = false },
            containerColor = ez.surface,
            title = { Text(stringResource(R.string.labels)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        placeholder = { Text(stringResource(R.string.create_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addNew() }),
                        trailingIcon = { IconButton(onClick = { addNew() }) { Icon(Icons.Filled.Add, stringResource(R.string.add)) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    allLabels.forEach { l ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { vm.toggleLabel(note.id, l) },
                        ) {
                            Checkbox(checked = l in note.labels, onCheckedChange = { vm.toggleLabel(note.id, l) })
                            Text(l)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLabels = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun ToolButton(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, description, tint = tint, modifier = Modifier.size(22.dp)) }
}

/** The = + − × ÷ ( ) % row above the keyboard. */
@Composable
private fun SymbolBar(onSymbol: (String) -> Unit, onTools: () -> Unit) {
    val ez = Ez.colors
    val keys = listOf("=" to "=", "+" to "+", "−" to "-", "×" to "×", "÷" to "÷", "(" to "(", ")" to ")", "%" to "%")
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(ez.keyboardBar)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        keys.forEachIndexed { i, (label, insert) ->
            val first = i == 0
            Surface(
                onClick = { onSymbol(insert) },
                shape = RoundedCornerShape(10.dp),
                color = if (first) ez.ink else ez.surface,
                contentColor = if (first) ez.onInk else ez.ink,
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(label, fontFamily = NoteFont, fontSize = 20.sp, fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Surface(
            onClick = onTools,
            shape = RoundedCornerShape(10.dp),
            color = Color.Transparent,
            contentColor = ez.ink,
            modifier = Modifier.weight(1f).height(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.MoreHoriz, stringResource(R.string.note_tools)) }
        }
    }
}

@Composable
private fun ChecklistEditor(
    note: Note,
    vm: NotesViewModel,
    textStyle: TextStyle,
    fg: Color,
    bg: Color,
    muted: Color,
    autoCalc: Boolean,
    focusItemId: Long?,
    onFocusHandled: () -> Unit,
    onFocusItem: (Long) -> Unit,
    onItemFocused: (Long) -> Unit,
    pendingInsert: Pair<Long, String>?,
    onInsertDone: () -> Unit,
) {
    val unchecked = note.items.filter { !it.checked }
    val checked = note.items.filter { it.checked }

    fun setItems(items: List<CheckItem>) = vm.updateNote(note.copy(items = items))

    @Composable
    fun row(item: CheckItem) = key(item.id) {
        ChecklistRow(
            item = item,
            autoCalc = autoCalc,
            textStyle = textStyle,
            fg = fg,
            bg = bg,
            muted = muted,
            requestFocus = focusItemId == item.id,
            onFocusHandled = onFocusHandled,
            onFocused = { onItemFocused(item.id) },
            insert = pendingInsert?.takeIf { it.first == item.id }?.second,
            onInsertDone = onInsertDone,
            onText = { t -> setItems(note.items.map { if (it.id == item.id) it.copy(text = t) else it }) },
            onToggle = { setItems(note.items.map { if (it.id == item.id) it.copy(checked = !it.checked) else it }) },
            onRemove = { setItems(note.items.filterNot { it.id == item.id }) },
            onEnter = { before, after ->
                val newItem = CheckItem(vm.newId(), after)
                val list = note.items.toMutableList()
                val idx = list.indexOfFirst { it.id == item.id }
                list[idx] = list[idx].copy(text = before)
                list.add(idx + 1, newItem)
                setItems(list)
                onFocusItem(newItem.id)
            },
        )
    }

    unchecked.forEach { row(it) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val newItem = CheckItem(vm.newId(), "")
                val list = note.items.toMutableList()
                val lastUnchecked = list.indexOfLast { !it.checked }
                list.add(lastUnchecked + 1, newItem)
                setItems(list)
                onFocusItem(newItem.id)
            }
            .padding(vertical = 10.dp),
    ) {
        Spacer(Modifier.width(12.dp))
        Icon(Icons.Filled.Add, null, tint = muted)
        Spacer(Modifier.width(14.dp))
        Text(stringResource(R.string.list_item), color = muted, style = textStyle)
    }

    if (checked.isNotEmpty()) {
        Text(
            stringResource(R.string.checked_items, checked.size),
            fontSize = 12.sp,
            color = muted,
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
        )
        checked.forEach { row(it) }
    }
}

@Composable
private fun ChecklistRow(
    item: CheckItem,
    autoCalc: Boolean,
    textStyle: TextStyle,
    fg: Color,
    bg: Color,
    muted: Color,
    requestFocus: Boolean,
    onFocusHandled: () -> Unit,
    onFocused: () -> Unit,
    insert: String?,
    onInsertDone: () -> Unit,
    onText: (String) -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    onEnter: (before: String, after: String) -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(item.text, TextRange(item.text.length))) }
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    fun change(v: TextFieldValue) {
        val nl = v.text.indexOf('\n')
        if (nl >= 0) {
            onEnter(v.text.substring(0, nl), v.text.substring(nl + 1).replace("\n", " "))
            return
        }
        val nv = calcValue(value, v, autoCalc)
        value = nv
        if (nv.text != item.text) onText(nv.text)
    }

    LaunchedEffect(item.text) {
        if (item.text != value.text) value = TextFieldValue(item.text, TextRange(item.text.length))
    }
    LaunchedEffect(requestFocus) {
        if (requestFocus) {
            runCatching { focusRequester.requestFocus() }
            onFocusHandled()
        }
    }
    LaunchedEffect(insert) {
        if (insert != null) {
            change(value.insert(insert))
            onInsertDone()
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = item.checked,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(checkedColor = fg, uncheckedColor = fg, checkmarkColor = bg),
        )
        Box(Modifier.weight(1f).padding(vertical = 4.dp)) {
            if (value.text.isEmpty()) Text(stringResource(R.string.list_item), style = textStyle, color = muted)
            BasicTextField(
                value = value,
                onValueChange = ::change,
                textStyle = if (item.checked) textStyle.copy(color = muted, textDecoration = TextDecoration.LineThrough) else textStyle,
                cursorBrush = SolidColor(fg),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onFocused()
                    },
            )
        }
        if (focused) {
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, stringResource(R.string.delete), tint = muted) }
        }
    }
}

@Composable
fun modeName(mode: CalcEngine.Mode): String = stringResource(
    when (mode) {
        CalcEngine.Mode.AUTO -> R.string.mode_auto
        CalcEngine.Mode.MANUAL -> R.string.mode_manual
        CalcEngine.Mode.OFF -> R.string.mode_off
    },
)
