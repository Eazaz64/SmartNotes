package com.eazaz.smartnotes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.eazaz.smartnotes.data.PdfStore
import com.eazaz.smartnotes.pdf.PdfFile
import com.eazaz.smartnotes.pdf.PdfMark
import com.eazaz.smartnotes.pdf.PdfPagesView
import com.eazaz.smartnotes.pdf.PdfTool
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.SmartNotesTheme
import com.eazaz.smartnotes.ui.theme.ThemePref
import com.eazaz.smartnotes.ui.theme.isAppDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * EZ Smart Notes' own PDF reader, used on phones where Google's PDF viewer can't run
 * (for example phones without Google Play system updates).
 * A floating tool bar (drag it to either side) holds highlighter, pen, eraser, text, pictures and shapes.
 */
class PdfReaderActivity : AppCompatActivity() {

    private lateinit var uri: Uri
    private var name = "PDF"
    private var folder = ""
    private val store by lazy { PdfStore(this) }
    private val prefs by lazy { getSharedPreferences("pdf_reader", Context.MODE_PRIVATE) }
    private lateinit var file: PdfFile
    private lateinit var view: PdfPagesView

    private var page by mutableIntStateOf(0)
    private var count by mutableIntStateOf(0)
    private var selection by mutableStateOf<String?>(null)
    private var highlightText by mutableStateOf<String?>(null)
    private var marksTick by mutableIntStateOf(0)
    private var tool by mutableStateOf(PdfTool.HIGHLIGHTER)
    private var flyout by mutableStateOf(false)
    private var imageMenu by mutableStateOf(false)
    private var selected by mutableStateOf<PdfMark?>(null)
    private var penIdx by mutableIntStateOf(0)
    private var hlIdx by mutableIntStateOf(0)
    private var shapeIdx by mutableIntStateOf(1)
    private var textIdx by mutableIntStateOf(0)
    private var sizeIdx by mutableIntStateOf(1)
    private var hlSizeIdx by mutableIntStateOf(1)
    private var textSize by mutableFloatStateOf(0.028f)
    private var textBold by mutableStateOf(false)
    private var shapeKind by mutableIntStateOf(PdfMark.BOX)
    private var collapsed by mutableStateOf(false)
    private var barRight by mutableStateOf(true)
    private var barYFrac by mutableFloatStateOf(0.12f)
    private var loadingText by mutableStateOf(false)
    private var saving by mutableStateOf(false)
    private var askSave by mutableStateOf(false)
    private var searching by mutableStateOf(false)
    private var query by mutableStateOf("")
    private var searchInfo by mutableStateOf("")
    private var textAsk by mutableStateOf<TextAsk?>(null)
    private var searchJob: Job? = null
    private var lastHit: Pair<Int, Int>? = null
    private var pendingOut: File? = null
    private var afterSave: (() -> Unit)? = null
    private var cameraFile: File? = null

    /** A text box being typed: new at page/x/y, or an existing one. */
    private class TextAsk(val page: Int, val x: Float, val y: Float, val mark: PdfMark?)

    private val saveCopy = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { target ->
        val out = pendingOut
        pendingOut = null
        if (target == null || out == null) { saving = false; afterSave = null; return@registerForActivityResult }
        lifecycleScope.launch {
            val ok = copyTo(out, target)
            toast(if (ok) R.string.pdf_saved_copy else R.string.pdf_open_failed)
            if (ok) {
                withContext(Dispatchers.IO) { file.close() }
                uri = target
                file = PdfFile(this@PdfReaderActivity, uri)
                view.textSource = { p -> file.pageText(p) }
                view.reload(uri)
            }
            done()
        }
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) addPicture(u)
    }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) addPicture(Uri.fromFile(f))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        ThemePref.load(this)
        enableEdgeToEdge()
        uri = intent.data ?: run { finish(); return }
        name = intent.getStringExtra(EXTRA_NAME) ?: DocumentFile.fromSingleUri(this, uri)?.name ?: "PDF"
        folder = intent.getStringExtra(EXTRA_FOLDER) ?: ""
        barRight = prefs.getBoolean("bar_right", true)
        barYFrac = prefs.getFloat("bar_y", 0.12f)
        collapsed = prefs.getBoolean("bar_collapsed", false)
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
                override fun onHighlightMade(text: String?) { highlightText = text }
                override fun onMarksChanged() { marksTick++ }
                override fun onTextLoading(loading: Boolean) { loadingText = loading }
                override fun onObjectSelected(mark: PdfMark?) { selected = mark; marksTick++ }
                override fun onRequestText(page: Int, x: Float, y: Float) { textAsk = TextAsk(page, x, y, null) }
                override fun onEditText(mark: PdfMark) { textAsk = TextAsk(mark.page, 0f, 0f, mark) }
                override fun onTouchStart() { flyout = false; imageMenu = false }
            }
            open(uri, start)
        }
        applyTool()

        setContent {
            SmartNotesTheme {
                val dark = isAppDark()
                view.backdrop = Ez.colors.ground.toArgb()
                view.darkPages = dark && ThemePref.darkPages
                Screen()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    flyout || imageMenu -> { flyout = false; imageMenu = false }
                    selected != null -> view.selectObject(null)
                    highlightText != null -> view.dismissHighlight()
                    selection != null -> view.clearSelection()
                    searching -> closeSearch()
                    view.hasChanges -> askSave = true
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
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                if (loadingText) {
                    CircularProgressIndicator(
                        color = ez.ink, strokeWidth = 2.dp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(22.dp),
                    )
                }
                val top = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                when {
                    highlightText != null -> HighlightBar(highlightText!!, top)
                    selection != null -> SelectionBar(selection!!, top)
                    else -> Hint(top)
                }
                ToolBar(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
            }
        }
        textAsk?.let { TextDialog(it) }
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
        val dark = isAppDark()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(ez.ground).statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp),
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
            IconButton(onClick = { ThemePref.setMode(this@PdfReaderActivity, if (dark) ThemePref.LIGHT else ThemePref.DARK) }) {
                Icon(if (dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, stringResource(R.string.theme), tint = ez.ink)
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

    /** Short tip when the tool changes. */
    @Composable
    private fun Hint(modifier: Modifier) {
        val ez = Ez.colors
        var hint by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(tool) {
            hint = when (tool) {
                PdfTool.HIGHLIGHTER -> R.string.pdf_hold_drag
                PdfTool.PEN, PdfTool.ERASER, PdfTool.SHAPE -> R.string.pdf_page_locked
                PdfTool.TEXT -> R.string.pdf_add_text
                else -> null
            }
            delay(2600)
            hint = null
        }
        val h = hint ?: return
        Surface(shape = RoundedCornerShape(14.dp), color = ez.ink.copy(alpha = 0.85f), contentColor = ez.onInk, modifier = modifier) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                if (h == R.string.pdf_page_locked) {
                    Icon(Icons.Outlined.Lock, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(stringResource(h), fontSize = 12.sp)
            }
        }
    }

    @Composable
    private fun Bar(modifier: Modifier, content: @Composable () -> Unit) {
        val ez = Ez.colors
        Surface(shape = RoundedCornerShape(22.dp), color = ez.ink, contentColor = ez.onInk, shadowElevation = 6.dp, modifier = modifier) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) { content() }
        }
    }

    @Composable
    private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
        val ez = Ez.colors
        TextButton(onClick = onClick) {
            Icon(icon, null, tint = ez.onInk, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = ez.onInk)
        }
    }

    @Composable
    private fun HighlightBar(text: String, modifier: Modifier) {
        val ez = Ez.colors
        Bar(modifier) {
            BarButton(Icons.Outlined.ContentCopy, stringResource(R.string.pdf_copy)) { copy(text); view.dismissHighlight() }
            BarButton(Icons.Outlined.Delete, stringResource(R.string.pdf_remove)) { view.removeLastHighlight() }
            IconButton(onClick = { view.dismissHighlight() }) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = ez.onInk) }
        }
    }

    @Composable
    private fun SelectionBar(text: String, modifier: Modifier) {
        val ez = Ez.colors
        Bar(modifier) {
            BarButton(Icons.Outlined.ContentCopy, stringResource(R.string.pdf_copy)) { copy(text); view.clearSelection() }
            BarButton(Icons.Outlined.Highlight, stringResource(R.string.tool_highlighter)) { view.highlightSelection(HIGHLIGHTS[hlIdx].toArgb()) }
            IconButton(onClick = { view.clearSelection() }) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = ez.onInk) }
        }
    }

    // ---------- the floating tool bar

    @Composable
    private fun ToolBar(maxW: Float, maxH: Float) {
        val ez = Ez.colors
        val density = LocalDensity.current
        val barW = with(density) { 46.dp.toPx() }
        val edge = with(density) { 8.dp.toPx() }
        var barH by remember { mutableFloatStateOf(with(density) { 440.dp.toPx() }) }
        var dragX by remember { mutableStateOf<Float?>(null) }
        var flyW by remember { mutableFloatStateOf(0f) }
        val restX = if (barRight) maxW - barW - edge else edge
        val x = dragX ?: restX
        val y = (barYFrac * maxH).coerceIn(edge, max(edge, maxH - barH - edge))

        if (collapsed) {
            val tabW = with(density) { 24.dp.toPx() }
            Surface(
                onClick = { collapsed = false; prefs.edit().putBoolean("bar_collapsed", false).apply() },
                shape = if (barRight) RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp) else RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
                color = ez.surface,
                shadowElevation = 4.dp,
                modifier = Modifier.offset { IntOffset((if (barRight) maxW - tabW else 0f).roundToInt(), y.roundToInt()) }.size(24.dp, 64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (barRight) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        null, tint = ez.ink,
                    )
                }
            }
            return
        }

        val toolIndex = when {
            imageMenu -> 5
            else -> when (tool) {
                PdfTool.HIGHLIGHTER -> 0; PdfTool.PEN -> 1; PdfTool.ERASER -> 2; PdfTool.TEXT -> 3; PdfTool.SHAPE -> 5; else -> 0
            }
        }
        val showFly = selected != null || imageMenu || (flyout && tool != PdfTool.ERASER)
        if (showFly) {
            val step = with(density) { 40.dp.toPx() }
            val fy = (y + with(density) { 22.dp.toPx() } + toolIndex * step).coerceIn(edge, max(edge, maxH - with(density) { 120.dp.toPx() }))
            val fx = if (barRight) x - flyW - edge else x + barW + edge
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ez.surface,
                shadowElevation = 6.dp,
                modifier = Modifier.offset { IntOffset(fx.roundToInt(), fy.roundToInt()) }.onSizeChanged { flyW = it.width.toFloat() },
            ) { Column(Modifier.padding(8.dp)) { Flyout() } }
        }

        Surface(
            shape = RoundedCornerShape(23.dp),
            color = ez.surface,
            shadowElevation = 6.dp,
            modifier = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.width(46.dp).onSizeChanged { barH = it.height.toFloat() },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().height(22.dp).pointerInput(maxW, maxH) {
                        detectDragGestures(
                            onDragStart = { dragX = if (barRight) maxW - barW - edge else edge; flyout = false },
                            onDragEnd = {
                                val cx = (dragX ?: restX) + barW / 2
                                barRight = cx > maxW / 2
                                dragX = null
                                prefs.edit().putBoolean("bar_right", barRight).putFloat("bar_y", barYFrac).apply()
                            },
                            onDragCancel = { dragX = null },
                        ) { change, amount ->
                            change.consume()
                            dragX = ((dragX ?: restX) + amount.x).coerceIn(0f, maxW - barW)
                            barYFrac = ((barYFrac * maxH + amount.y) / maxH).coerceIn(0f, 0.95f)
                        }
                    },
                ) { Icon(Icons.Outlined.DragHandle, stringResource(R.string.pdf_move_tools), tint = ez.muted, modifier = Modifier.size(18.dp)) }
                ToolIcon(Icons.Outlined.Highlight, R.string.tool_highlighter, tool == PdfTool.HIGHLIGHTER) { pick(PdfTool.HIGHLIGHTER) }
                ToolIcon(Icons.Outlined.Create, R.string.tool_pen, tool == PdfTool.PEN) { pick(PdfTool.PEN) }
                ToolIcon(Icons.Outlined.CleaningServices, R.string.tool_eraser, tool == PdfTool.ERASER) { pick(PdfTool.ERASER) }
                ToolIcon(Icons.Outlined.TextFields, R.string.tool_text, tool == PdfTool.TEXT) { pick(PdfTool.TEXT) }
                ToolIcon(Icons.Outlined.Image, R.string.tool_image, imageMenu) { imageMenu = !imageMenu; flyout = false }
                ToolIcon(Icons.Outlined.CropSquare, R.string.tool_shapes, tool == PdfTool.SHAPE) { pick(PdfTool.SHAPE) }
                HorizontalDivider(color = ez.line, modifier = Modifier.width(24.dp).padding(vertical = 3.dp))
                val tick = marksTick
                ToolIcon(Icons.AutoMirrored.Filled.Undo, R.string.undo, false, enabled = tick >= 0 && view.canUndo) { view.undo() }
                ToolIcon(Icons.AutoMirrored.Filled.Redo, R.string.redo, false, enabled = tick >= 0 && view.canRedo) { view.redo() }
                ToolIcon(
                    if (barRight) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    R.string.pdf_hide_tools, false,
                ) {
                    collapsed = true; flyout = false; imageMenu = false
                    prefs.edit().putBoolean("bar_collapsed", true).apply()
                }
            }
        }
    }

    @Composable
    private fun ToolIcon(icon: ImageVector, label: Int, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
        val ez = Ez.colors
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp).size(38.dp)
                .background(if (on) ez.soft else Color.Transparent, RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = onClick),
        ) {
            Icon(icon, stringResource(label), tint = if (enabled) ez.ink else ez.line, modifier = Modifier.size(21.dp))
        }
    }

    private fun pick(t: PdfTool) {
        imageMenu = false
        if (tool == t) { flyout = !flyout; return }
        tool = t
        flyout = t != PdfTool.ERASER
        applyTool()
    }

    @Composable
    private fun Flyout() {
        val sel = selected
        when {
            sel != null -> ObjectOptions(sel)
            imageMenu -> Row {
                FlyButton(Icons.Outlined.PhotoLibrary, R.string.pdf_gallery) { imageMenu = false; runCatching { pickImage.launch("image/*") } }
                FlyButton(Icons.Outlined.CameraAlt, R.string.pdf_camera) { imageMenu = false; openCamera() }
            }
            tool == PdfTool.HIGHLIGHTER -> {
                Colors(HIGHLIGHTS, hlIdx) { hlIdx = it; applyTool() }
                Sizes(hlSizeIdx) { hlSizeIdx = it; applyTool() }
            }
            tool == PdfTool.PEN -> {
                Colors(PENS, penIdx) { penIdx = it; applyTool() }
                Sizes(sizeIdx) { sizeIdx = it; applyTool() }
            }
            tool == PdfTool.SHAPE -> {
                Row {
                    ShapeIcon(Icons.Outlined.HorizontalRule, PdfMark.LINE)
                    ShapeIcon(Icons.Outlined.CropSquare, PdfMark.BOX)
                    ShapeIcon(Icons.Outlined.Circle, PdfMark.CIRCLE)
                    ShapeIcon(Icons.Outlined.NorthEast, PdfMark.ARROW)
                }
                Colors(PENS, shapeIdx) { shapeIdx = it; applyTool() }
                Sizes(sizeIdx) { sizeIdx = it; applyTool() }
            }
            tool == PdfTool.TEXT -> {
                Colors(PENS, textIdx) { textIdx = it; applyTool() }
                Row {
                    SmallIcon(Icons.Outlined.TextDecrease) { textSize = (textSize / 1.2f).coerceAtLeast(0.012f); applyTool() }
                    SmallIcon(Icons.Outlined.TextIncrease) { textSize = (textSize * 1.2f).coerceAtMost(0.12f); applyTool() }
                    SmallIcon(Icons.Outlined.FormatBold, on = textBold) { textBold = !textBold; applyTool() }
                }
            }
        }
    }

    @Composable
    private fun ObjectOptions(m: PdfMark) {
        val tick = marksTick
        when {
            m.kind == PdfMark.TEXT -> {
                Row {
                    SmallIcon(Icons.Outlined.Edit) { textAsk = TextAsk(m.page, 0f, 0f, m) }
                    SmallIcon(Icons.Outlined.TextDecrease) { view.editSelected { it.textSize = (it.textSize / 1.2f).coerceAtLeast(0.012f) } }
                    SmallIcon(Icons.Outlined.TextIncrease) { view.editSelected { it.textSize = (it.textSize * 1.2f).coerceAtMost(0.12f) } }
                    SmallIcon(Icons.Outlined.FormatBold, on = tick >= 0 && m.bold) { view.editSelected { it.bold = !it.bold } }
                    SmallIcon(Icons.Outlined.Delete) { view.deleteSelected() }
                }
                Colors(PENS, PENS.indexOfFirst { it.toArgb() == m.color }) { i -> view.editSelected { it.color = PENS[i].toArgb() } }
            }
            m.isShape -> {
                Colors(PENS, PENS.indexOfFirst { it.toArgb() == m.color }) { i -> view.editSelected { it.color = PENS[i].toArgb() } }
                Row { SmallIcon(Icons.Outlined.Delete) { view.deleteSelected() } }
            }
            else -> Row { SmallIcon(Icons.Outlined.Delete) { view.deleteSelected() } }
        }
    }

    @Composable
    private fun Colors(list: List<Color>, sel: Int, onPick: (Int) -> Unit) {
        val ez = Ez.colors
        Row(Modifier.padding(vertical = 3.dp)) {
            list.forEachIndexed { i, c ->
                Box(
                    Modifier.padding(horizontal = 3.dp).size(28.dp)
                        .border(if (i == sel) 2.5.dp else 1.dp, if (i == sel) ez.ink else ez.line, CircleShape)
                        .padding(4.dp).background(c, CircleShape)
                        .clickable { onPick(i) },
                )
            }
        }
    }

    @Composable
    private fun Sizes(sel: Int, onPick: (Int) -> Unit) {
        val ez = Ez.colors
        Row(Modifier.padding(vertical = 3.dp)) {
            SIZES.forEachIndexed { i, s ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 3.dp).size(32.dp)
                        .background(if (i == sel) ez.soft else Color.Transparent, CircleShape)
                        .clickable { onPick(i) },
                ) { Box(Modifier.size((4 + s * 4).dp).background(ez.ink, CircleShape)) }
            }
        }
    }

    @Composable
    private fun ShapeIcon(icon: ImageVector, kind: Int) {
        SmallIcon(icon, on = shapeKind == kind) { shapeKind = kind; applyTool() }
    }

    @Composable
    private fun SmallIcon(icon: ImageVector, on: Boolean = false, onClick: () -> Unit) {
        val ez = Ez.colors
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(2.dp).size(36.dp)
                .background(if (on) ez.soft else Color.Transparent, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick),
        ) { Icon(icon, null, tint = ez.ink, modifier = Modifier.size(20.dp)) }
    }

    @Composable
    private fun FlyButton(icon: ImageVector, label: Int, onClick: () -> Unit) {
        val ez = Ez.colors
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(2.dp).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Icon(icon, null, tint = ez.ink, modifier = Modifier.size(22.dp))
            Text(stringResource(label), fontSize = 11.sp, color = ez.ink)
        }
    }

    @Composable
    private fun TextDialog(ask: TextAsk) {
        val ez = Ez.colors
        var text by remember(ask) { mutableStateOf(ask.mark?.text ?: "") }
        AlertDialog(
            onDismissRequest = { textAsk = null },
            containerColor = ez.surface,
            title = { Text(stringResource(if (ask.mark == null) R.string.pdf_add_text else R.string.pdf_edit)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(stringResource(R.string.pdf_type_here)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val m = ask.mark
                    if (m == null) view.addText(ask.page, ask.x, ask.y, text)
                    else if (text.isBlank()) { view.selectObject(m); view.deleteSelected() }
                    else { view.selectObject(m); view.editSelected { it.text = text } }
                    textAsk = null
                }) { Text(stringResource(R.string.ok), color = ez.ink) }
            },
            dismissButton = { TextButton(onClick = { textAsk = null }) { Text(stringResource(R.string.cancel), color = ez.ink) } },
        )
    }

    // ------------------------------------------------------------------ actions

    private fun applyTool() {
        view.tool = tool
        view.penColor = PENS[penIdx].toArgb()
        view.highlightColor = HIGHLIGHTS[hlIdx].toArgb()
        view.shapeColor = PENS[shapeIdx].toArgb()
        view.textColor = PENS[textIdx].toArgb()
        view.textSize = textSize
        view.textBold = textBold
        view.shapeKind = shapeKind
        view.penWidth = 0.0022f * SIZES[sizeIdx]
        view.highlightWidth = 0.012f * SIZES[hlSizeIdx]
    }

    private fun copy(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("PDF", text))
        toast(R.string.copied)
    }

    private fun openCamera() {
        runCatching {
            val dir = File(cacheDir, "camera").apply { mkdirs() }
            val f = File(dir, "pdf_photo.jpg")
            cameraFile = f
            takePhoto.launch(FileProvider.getUriForFile(this, "$packageName.fileprovider", f))
        }
    }

    private fun addPicture(u: Uri) {
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { loadPicture(u) }.getOrNull() }
            if (bmp == null) toast(R.string.pdf_open_failed) else view.addImage(bmp)
        }
    }

    /** Reads a picture at most 1600 px wide/tall, turned the right way up. */
    private fun loadPicture(u: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val bmp = contentResolver.openInputStream(u)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rot = runCatching { contentResolver.openInputStream(u)?.use { ExifInterface(it).rotationDegrees } ?: 0 }.getOrDefault(0)
        if (rot == 0) return bmp
        val m = android.graphics.Matrix().apply { postRotate(rot.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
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
                        step == 0 -> s.indexOf(q, ignoreCase = true)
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
        view.selectObject(null)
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
