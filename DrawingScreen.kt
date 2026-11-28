package com.eazaz.smartnotes.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.data.DrawStroke
import com.eazaz.smartnotes.data.DrawTool
import com.eazaz.smartnotes.data.Drawing
import com.eazaz.smartnotes.data.DrawingRenderer
import com.eazaz.smartnotes.ui.theme.Ez

private val INKS = listOf(
    Color(0xFF151515), Color(0xFF8A8A84), Color(0xFFDC2626), Color(0xFFE8590C),
    Color(0xFFF2C94C), Color(0xFF15803D), Color(0xFF2563EB), Color(0xFF7C3AED),
)
private val SIZES_DP = listOf(2.5f, 5f, 10f)

/**
 * Full-screen drawing, or marking up a photo ([background]).
 * One finger draws; two fingers zoom and move. Back (or ✓) saves into the note.
 */
@Composable
fun DrawingScreen(
    initial: Drawing?,
    background: Bitmap?,
    title: String? = null,
    subtitle: String? = null,
    onSave: (Drawing?) -> Unit,
) {
    val ez = Ez.colors
    val density = LocalDensity.current.density
    val markup = background != null

    val strokes = remember { mutableStateListOf<DrawStroke>().apply { initial?.strokes?.let { addAll(it) } } }
    val history = remember { mutableListOf<List<DrawStroke>>() }
    val redo = remember { mutableListOf<List<DrawStroke>>() }
    var historyTick by remember { mutableIntStateOf(0) }
    var grid by remember { mutableStateOf(initial?.grid ?: false) }
    var tool by remember { mutableStateOf(if (markup) DrawTool.HIGHLIGHTER else DrawTool.PEN) }
    var color by remember { mutableStateOf(if (markup) INKS[4] else INKS[0]) }
    var sizeIdx by remember { mutableIntStateOf(1) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var base by remember { mutableStateOf(initial?.let { IntSize(it.width, it.height) }) }
    val current = remember { ArrayList<Float>() }
    var selected by remember { mutableStateOf<Int?>(null) }
    var textEdit by remember { mutableStateOf<TextEdit?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var erasedThisGesture by remember { mutableStateOf(false) }
    // view: drawing point p is shown at p * scaleNow() + offsetNow()
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    // Read live (not captured) so a running two-finger gesture always sees the current view.
    fun fitNow(): Float {
        val b = base ?: return 1f
        if (canvasSize.width == 0 || b.width == 0) return 1f
        return minOf(canvasSize.width.toFloat() / b.width, canvasSize.height.toFloat() / b.height)
    }
    fun fitOffsetNow(): Offset {
        val b = base ?: return Offset.Zero
        val f = fitNow()
        return Offset((canvasSize.width - b.width * f) / 2f, (canvasSize.height - b.height * f) / 2f)
    }
    fun scaleNow() = fitNow() * zoom
    fun offsetNow() = fitOffsetNow() * zoom + pan

    /** Where an item's box is on screen. */
    fun screenRect(st: DrawStroke): android.graphics.RectF {
        val b = DrawingRenderer.bounds(st)
        val k = scaleNow(); val o = offsetNow()
        return android.graphics.RectF(b.left * k + o.x, b.top * k + o.y, b.right * k + o.x, b.bottom * k + o.y)
    }
    fun handleScreen(st: DrawStroke): Offset = screenRect(st).let { Offset(it.right, it.bottom) }

    fun snapshot() {
        history.add(strokes.toList())
        if (history.size > 60) history.removeAt(0)
        redo.clear()
        historyTick++
    }

    fun widthFor(t: DrawTool): Float {
        val w = SIZES_DP[sizeIdx] * density / scaleNow()
        return when (t) {
            DrawTool.MARKER -> w * 2f
            DrawTool.HIGHLIGHTER -> w * 4f
            else -> w
        }
    }

    fun toDrawing(p: Offset): Offset {
        val o = offsetNow(); val k = scaleNow()
        return Offset((p.x - o.x) / k, (p.y - o.y) / k)
    }

    fun eraseAt(p: Offset) {
        val r = 14f * density / scaleNow()
        val hit = strokes.filter { DrawingRenderer.hits(it, p.x, p.y, r) }
        if (hit.isNotEmpty()) {
            if (!erasedThisGesture) { snapshot(); erasedThisGesture = true }
            strokes.removeAll(hit)
        }
    }

    fun commit() {
        if (current.size >= 2) {
            snapshot()
            strokes.add(DrawStroke(tool, color.toArgb(), widthFor(tool), current.toFloatArray()))
        }
        current.clear()
        tick++
    }

    fun save() {
        val size = base ?: canvasSize
        if (strokes.isEmpty() && initial == null) onSave(null)
        else onSave(Drawing(size.width, size.height, grid, strokes.toList(), initial?.background))
    }

    BackHandler { save() }

    textEdit?.let { te ->
        TextBoxDialog(
            edit = te,
            onDone = { r ->
                textEdit = null
                val existing = r.index?.takeIf { it in strokes.indices }
                val sizePx = if (existing != null && r.size == te.size) strokes[existing].width
                else TEXT_SIZES_DP[r.size] * density / scaleNow()
                if (r.text.isBlank()) {
                    if (existing != null) { snapshot(); strokes.removeAt(existing); selected = null }
                } else {
                    snapshot()
                    val st = DrawStroke(DrawTool.TEXT, r.color, sizePx, floatArrayOf(r.x, r.y), r.text.trimEnd(), r.bold)
                    if (existing != null) strokes[existing] = st else strokes.add(st)
                }
                tick++
            },
            onDelete = te.index?.let { i ->
                {
                    textEdit = null
                    if (i in strokes.indices) { snapshot(); strokes.removeAt(i); selected = null }
                }
            },
            onCancel = { textEdit = null },
        )
    }

    Column(Modifier.fillMaxSize().background(ez.ground)) {
        // ---------- top bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().background(ez.ground).statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = { save() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = ez.ink) }
            Column(Modifier.weight(1f)) {
                Text(
                    title ?: stringResource(if (markup) R.string.mark_up else R.string.drawing),
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ez.ink, maxLines = 1,
                )
                if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = ez.muted)
            }
            if (zoom > 1.01f) {
                IconButton(onClick = { zoom = 1f; pan = Offset.Zero }) {
                    Icon(Icons.Outlined.ZoomOutMap, stringResource(R.string.fit_screen), tint = ez.ink)
                }
            }
            val canUndo = historyTick >= 0 && history.isNotEmpty()
            val canRedo = historyTick >= 0 && redo.isNotEmpty()
            IconButton(enabled = canUndo, onClick = {
                redo.add(strokes.toList())
                val prev = history.removeAt(history.size - 1)
                strokes.clear(); strokes.addAll(prev)
                selected = null
                historyTick++
            }) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo), tint = if (canUndo) ez.ink else ez.chipLine) }
            IconButton(enabled = canRedo, onClick = {
                history.add(strokes.toList())
                val next = redo.removeAt(redo.size - 1)
                strokes.clear(); strokes.addAll(next)
                selected = null
                historyTick++
            }) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo), tint = if (canRedo) ez.ink else ez.chipLine) }
            if (!markup) {
                IconButton(onClick = { grid = !grid }) {
                    Icon(Icons.Outlined.GridOn, stringResource(R.string.grid_paper), tint = if (grid) ez.counted else ez.ink)
                }
            }
            Surface(onClick = { save() }, shape = CircleShape, color = ez.ink, contentColor = ez.onInk, modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, stringResource(R.string.done), Modifier.size(20.dp)) }
            }
        }

        // ---------- paper / photo
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, ez.line, RoundedCornerShape(16.dp)),
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged {
                        canvasSize = it
                        if (base == null && it.width > 0) base = it
                    }
                    .pointerInput(tool, color, sizeIdx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var multi = false
                            erasedThisGesture = false
                            current.clear()
                            val d0 = toDrawing(down.position)
                            val picking = tool == DrawTool.SELECT || tool == DrawTool.TEXT
                            // Select tool: grab the resize handle, or pick an item to move
                            var resizing = false
                            var moving = false
                            var orig: DrawStroke? = null
                            var origin = Offset.Zero
                            var changed = false
                            var moved = false
                            if (tool == DrawTool.SELECT) {
                                val sel = selected?.takeIf { it in strokes.indices }
                                val handle = sel?.let { handleScreen(strokes[it]) }
                                if (sel != null && handle != null && (handle - down.position).getDistance() < 30f * density) {
                                    resizing = true
                                    orig = strokes[sel]
                                    val bx = DrawingRenderer.bounds(strokes[sel])
                                    origin = Offset(bx.left, bx.top)
                                } else {
                                    val idx = DrawingRenderer.pick(strokes, d0.x, d0.y, 12f * density / scaleNow())
                                    selected = idx.takeIf { it >= 0 }
                                    if (idx >= 0) { moving = true; orig = strokes[idx] }
                                }
                            } else if (!picking) {
                                if (tool == DrawTool.ERASER) eraseAt(d0)
                                else { current.add(d0.x); current.add(d0.y); if (tool.isShape) { current.add(d0.x); current.add(d0.y) } }
                            }
                            tick++
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    if (!multi) { multi = true; current.clear(); tick++ }
                                    // two fingers: zoom around the fingers and move
                                    val z = event.calculateZoom()
                                    val p = event.calculatePan()
                                    val c = event.calculateCentroid(useCurrent = true)
                                    val newZoom = (zoom * z).coerceIn(1f, 6f)
                                    val k = newZoom / zoom
                                    // keep the point under the fingers in place
                                    val fo = fitOffsetNow()
                                    val curOffset = fo * zoom + pan
                                    val newOffset = c - (c - curOffset) * k + p
                                    zoom = newZoom
                                    pan = if (newZoom <= 1.001f) Offset.Zero else newOffset - fo * newZoom
                                    event.changes.forEach { it.consume() }
                                } else if (!multi && picking) {
                                    val ch = pressed[0]
                                    val d = toDrawing(ch.position)
                                    if ((ch.position - down.position).getDistance() > 8f * density) moved = true
                                    val sel = selected
                                    val o = orig
                                    if (sel != null && o != null && sel in strokes.indices && (moving || resizing) && moved) {
                                        if (!changed) { snapshot(); changed = true }
                                        strokes[sel] = if (moving) o.moved(d.x - d0.x, d.y - d0.y) else {
                                            val start = (d0 - origin).getDistance().coerceAtLeast(1f)
                                            val k = ((d - origin).getDistance() / start).coerceIn(0.2f, 8f)
                                            o.scaled(k, origin.x, origin.y)
                                        }
                                    }
                                    ch.consume()
                                    tick++
                                } else if (!multi) {
                                    val ch = pressed[0]
                                    val d = toDrawing(ch.position)
                                    when {
                                        tool == DrawTool.ERASER -> eraseAt(d)
                                        tool.isShape -> { if (current.size >= 4) { current[2] = d.x; current[3] = d.y } }
                                        else -> { current.add(d.x); current.add(d.y) }
                                    }
                                    ch.consume()
                                    tick++
                                }
                            }
                            if (picking) {
                                if (tool == DrawTool.TEXT && !multi && !moved) {
                                    // tap: edit the text box under the finger, or start a new one
                                    val idx = DrawingRenderer.pick(strokes, d0.x, d0.y, 12f * density / scaleNow())
                                    val hit = strokes.getOrNull(idx)?.takeIf { it.tool == DrawTool.TEXT }
                                    textEdit = if (hit != null) TextEdit(idx, hit.points[0], hit.points[1], hit.text ?: "",
                                        textSizeIndex(hit.width * scaleNow() / density), hit.bold, hit.color)
                                    else TextEdit(null, d0.x, d0.y, "", 1, false, color.toArgb())
                                }
                                tick++
                            } else if (!multi && tool != DrawTool.ERASER) {
                                if (tool.isShape && current.size >= 4 && current[0] == current[2] && current[1] == current[3]) current.clear()
                                commit()
                            } else { current.clear(); tick++ }
                        }
                    },
            ) {
                tick.let { } // redraw while drawing
                val bs = base
                drawIntoCanvas { c ->
                    val n = c.nativeCanvas
                    n.save()
                    n.clipRect(0f, 0f, size.width, size.height)
                    // only our own box: around the paper/photo
                    n.drawRect(0f, 0f, size.width, size.height, android.graphics.Paint().apply {
                        this.color = if (markup) 0xFF2B2B29.toInt() else DrawingRenderer.PAPER
                    })
                    val vo = offsetNow()
                    val vs = scaleNow()
                    n.translate(vo.x, vo.y)
                    n.scale(vs, vs)
                    if (bs != null) {
                        if (background != null) {
                            n.drawBitmap(background, null, android.graphics.RectF(0f, 0f, bs.width.toFloat(), bs.height.toFloat()),
                                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                        } else {
                            n.drawRect(0f, 0f, bs.width.toFloat(), bs.height.toFloat(), android.graphics.Paint().apply { this.color = DrawingRenderer.PAPER })
                        }
                        if (grid) {
                            n.save()
                            n.clipRect(0f, 0f, bs.width.toFloat(), bs.height.toFloat())
                            DrawingRenderer.drawGrid(n, bs.width.toFloat(), bs.height.toFloat(), DrawingRenderer.GRID_STEP)
                            n.restore()
                        }
                    }
                    strokes.forEach { DrawingRenderer.drawStroke(n, it) }
                    if (current.size >= 2 && tool != DrawTool.ERASER && tool != DrawTool.SELECT && tool != DrawTool.TEXT) {
                        DrawingRenderer.drawStroke(n, DrawStroke(tool, color.toArgb(), widthFor(tool), current.toFloatArray()))
                    }
                    n.restore()
                    // selection: dashed frame + resize handle (in screen pixels)
                    val sel = selected
                    if (tool == DrawTool.SELECT && sel != null && sel in strokes.indices) {
                        val r = screenRect(strokes[sel])
                        val blue = 0xFF2563EB.toInt()
                        n.drawRect(r, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.5f * density; this.color = blue
                            pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
                        })
                        val h = 8f * density
                        n.drawRoundRect(android.graphics.RectF(r.right - h, r.bottom - h, r.right + h, r.bottom + h), 4f * density, 4f * density,
                            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = blue })
                    }
                }
            }
            // Duplicate / Delete (/ Edit) above the selected item
            val sel = selected
            if (tool == DrawTool.SELECT && sel != null && sel in strokes.indices) {
                tick.let { }
                val r = screenRect(strokes[sel])
                val item = strokes[sel]
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.offset {
                        IntOffset(r.left.toInt().coerceAtLeast(0), (r.top - 44f * density).toInt().coerceAtLeast(0))
                    },
                ) {
                    if (item.tool == DrawTool.TEXT) Pill(stringResource(R.string.edit)) {
                        textEdit = TextEdit(sel, item.points[0], item.points[1], item.text ?: "",
                            textSizeIndex(item.width * scaleNow() / density), item.bold, item.color)
                    }
                    Pill(stringResource(R.string.duplicate)) {
                        snapshot()
                        val off = 24f * density / scaleNow()
                        strokes.add(item.moved(off, off))
                        selected = strokes.size - 1
                    }
                    Pill(stringResource(R.string.delete)) {
                        snapshot()
                        strokes.removeAt(sel)
                        selected = null
                    }
                }
            }
        }

        // ---------- tools
        Column(Modifier.fillMaxWidth().background(ez.ground).navigationBarsPadding().padding(vertical = 8.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            ) {
                listOf(
                    DrawTool.SELECT to Icons.Outlined.NearMe,
                    DrawTool.TEXT to Icons.Outlined.TextFields,
                    DrawTool.PEN to Icons.Outlined.Create,
                    DrawTool.MARKER to Icons.Outlined.Brush,
                    DrawTool.HIGHLIGHTER to Icons.Outlined.Highlight,
                    DrawTool.ERASER to Icons.Outlined.CleaningServices,
                    DrawTool.LINE to Icons.Outlined.HorizontalRule,
                    DrawTool.RECT to Icons.Outlined.CropSquare,
                    DrawTool.OVAL to Icons.Outlined.Circle,
                    DrawTool.ARROW to Icons.Outlined.NorthEast,
                ).forEach { (t, icon) -> ToolChip(icon, toolName(t), tool == t) { tool = t; if (t != DrawTool.SELECT) selected = null } }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                INKS.forEach { c ->
                    val sel = c == color
                    Box(
                        Modifier
                            .padding(end = 8.dp)
                            .size(32.dp)
                            .border(if (sel) BorderStroke(2.5.dp, ez.ink) else BorderStroke(1.dp, ez.line), CircleShape)
                            .padding(4.dp)
                            .background(c, CircleShape)
                            .clickable {
                                color = c
                                // recolour the selected item
                                val sl = selected
                                if (tool == DrawTool.SELECT && sl != null && sl in strokes.indices) {
                                    snapshot(); strokes[sl] = strokes[sl].copy(color = c.toArgb())
                                } else if (tool == DrawTool.ERASER || tool == DrawTool.SELECT) tool = DrawTool.PEN
                            },
                    )
                }
                Spacer(Modifier.width(8.dp))
                SIZES_DP.forEachIndexed { i, s ->
                    val sel = i == sizeIdx
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(36.dp)
                            .background(if (sel) ez.soft else Color.Transparent, CircleShape)
                            .clickable { sizeIdx = i },
                    ) {
                        Box(Modifier.size((s * 1.6f).dp).background(ez.ink, CircleShape))
                    }
                }
            }
        }
    }
}

/** A text box being typed. [index] = existing item being edited, or null for a new one. */
private data class TextEdit(val index: Int?, val x: Float, val y: Float, val text: String, val size: Int, val bold: Boolean, val color: Int)

private val TEXT_SIZES_DP = listOf(14f, 20f, 30f)

private fun textSizeIndex(dp: Float): Int = TEXT_SIZES_DP.indices.minByOrNull { kotlin.math.abs(TEXT_SIZES_DP[it] - dp) } ?: 1

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(15.dp), color = Color(0xFF151515), contentColor = Color.White, modifier = Modifier.height(30.dp)) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TextBoxDialog(edit: TextEdit, onDone: (TextEdit) -> Unit, onDelete: (() -> Unit)?, onCancel: () -> Unit) {
    val ez = Ez.colors
    var text by remember { mutableStateOf(edit.text) }
    var size by remember { mutableIntStateOf(edit.size) }
    var bold by remember { mutableStateOf(edit.bold) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = ez.surface,
        title = { Text(stringResource(R.string.tool_text)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    minLines = 2,
                    placeholder = { Text(stringResource(R.string.type_here)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("S", "M", "L").forEachIndexed { i, l ->
                        Pill2(l, size == i) { size = i }
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill2("B", bold, bold = true) { bold = !bold }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(edit.copy(text = text, size = size, bold = bold)) }) { Text(stringResource(R.string.done), color = ez.ink) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(stringResource(R.string.delete), color = ez.ink) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel), color = ez.ink) }
            }
        },
    )
}

@Composable
private fun Pill2(text: String, selected: Boolean, bold: Boolean = false, onClick: () -> Unit) {
    val ez = Ez.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) ez.ink else ez.surface,
        contentColor = if (selected) ez.onInk else ez.ink,
        border = if (selected) null else BorderStroke(1.dp, ez.line),
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(text, fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold) }
    }
}

@Composable
private fun toolName(t: DrawTool): String = stringResource(
    when (t) {
        DrawTool.PEN -> R.string.tool_pen
        DrawTool.MARKER -> R.string.tool_marker
        DrawTool.HIGHLIGHTER -> R.string.tool_highlighter
        DrawTool.ERASER -> R.string.tool_eraser
        DrawTool.LINE -> R.string.tool_line
        DrawTool.RECT -> R.string.tool_box
        DrawTool.OVAL -> R.string.tool_circle
        DrawTool.ARROW -> R.string.tool_arrow
        DrawTool.TEXT -> R.string.tool_text
        DrawTool.SELECT -> R.string.tool_select
    },
)

@Composable
private fun ToolChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val ez = Ez.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) ez.ink else ez.surface,
        contentColor = if (selected) ez.onInk else ez.ink,
        border = if (selected) null else BorderStroke(1.dp, ez.line),
        modifier = Modifier.size(width = 54.dp, height = 52.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, label, Modifier.size(20.dp))
            Text(label, fontSize = 9.sp, maxLines = 1)
        }
    }
}
