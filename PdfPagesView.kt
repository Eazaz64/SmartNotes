package com.eazaz.smartnotes.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Annotation tools. HIGHLIGHTER and TEXT leave the page free to scroll and zoom;
 * PEN, ERASER and SHAPE lock it (two fingers still move it).
 */
enum class PdfTool { NONE, HIGHLIGHTER, PEN, ERASER, TEXT, SHAPE }

/**
 * A mark on a page. Coordinates are relative to the page *width* (x 0..1, y 0..height/width).
 * PEN/HIGHLIGHTER: [pts] = x,y pairs. RECTS (text highlight): l,t,r,b quads.
 * TEXT/IMAGE: [pts] = l,t,r,b box. LINE/BOX/CIRCLE/ARROW: x1,y1,x2,y2.
 */
class PdfMark(val page: Int, var kind: Int, var color: Int, var width: Float, var pts: FloatArray) {
    var text: String = ""
    var bold = false
    var textSize = 0.028f
    var image: Bitmap? = null
    var path: Path? = null
    internal var layout: StaticLayout? = null
    internal var layoutKey = ""

    val isObject get() = kind >= TEXT
    val isShape get() = kind >= LINE

    class Snap(val pts: FloatArray, val text: String, val bold: Boolean, val size: Float, val color: Int)

    fun snap() = Snap(pts.copyOf(), text, bold, textSize, color)
    fun restore(s: Snap) {
        pts = s.pts.copyOf(); text = s.text; bold = s.bold; textSize = s.size; color = s.color
        path = null; layout = null
    }

    /** l,t,r,b of the mark. */
    fun bounds(out: RectF) {
        val p = pts
        if (p.size < 2) { out.setEmpty(); return }
        var l = p[0]; var t = p[1]; var r = p[0]; var b = p[1]
        var k = 0
        while (k + 1 < p.size) {
            l = min(l, p[k]); r = max(r, p[k]); t = min(t, p[k + 1]); b = max(b, p[k + 1])
            k += 2
        }
        out.set(l, t, r, b)
    }

    companion object {
        const val PEN = 0
        const val HIGHLIGHTER = 1
        const val RECTS = 2
        const val TEXT = 3
        const val IMAGE = 4
        const val LINE = 5
        const val BOX = 6
        const val CIRCLE = 7
        const val ARROW = 8
    }
}

/** One character of page text, relative to the page width like [PdfMark]. [real] = false for added spaces/line breaks. */
class PdfChar(val c: Char, val l: Float, val t: Float, val r: Float, val b: Float, val real: Boolean)

/** Lays out a text box: [unit] = pixels per page width. */
fun pdfTextLayout(m: PdfMark, unit: Float, color: Int): StaticLayout {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = max(1f, m.textSize * unit)
        this.color = color
        typeface = if (m.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
    val w = max(1, ((m.pts[2] - m.pts[0]) * unit).toInt())
    val text = m.text.ifEmpty { " " }
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .build()
}

/** Draws an arrow head at x2,y2 in the current canvas units. */
fun pdfArrowHead(x1: Float, y1: Float, x2: Float, y2: Float, size: Float, out: FloatArray) {
    val a = atan2(y2 - y1, x2 - x1)
    out[0] = x2 - size * cos(a - 0.5f); out[1] = y2 - size * sin(a - 0.5f)
    out[2] = x2 - size * cos(a + 0.5f); out[3] = y2 - size * sin(a + 0.5f)
}

/**
 * The built-in PDF reader view, works on every phone (Android's own PdfRenderer):
 * continuous pages, fling scrolling, pinch / double-tap zoom with sharp re-rendering,
 * pan to every edge, fast-scroll thumb, highlighter that follows the text,
 * pen / eraser / shapes, text boxes and pictures that can be moved and resized.
 */
class PdfPagesView(context: Context) : View(context) {

    interface Listener {
        fun onOpened(pageCount: Int) {}
        fun onOpenFailed(error: Throwable) {}
        fun onPageChanged(page: Int, count: Int) {}
        fun onSelectionChanged(text: String?) {}
        fun onHighlightMade(text: String?) {}
        fun onMarksChanged() {}
        fun onTextLoading(loading: Boolean) {}
        fun onObjectSelected(mark: PdfMark?) {}
        fun onRequestText(page: Int, x: Float, y: Float) {}
        fun onEditText(mark: PdfMark) {}
        fun onTouchStart() {}
        fun onTap() {}
    }

    var listener: Listener? = null

    /** Gives page text for selection (runs off the main thread). */
    var textSource: ((Int) -> List<PdfChar>)? = null

    // ---------- look
    private val dp = resources.displayMetrics.density
    private val margin = 6 * dp
    private val gap = 8 * dp
    var backdrop: Int = 0xFFECEAE6.toInt()
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Shows pages with inverted colours (night reading). */
    var darkPages = false
        set(v) {
            if (field == v) return
            field = v
            bmpPaint.colorFilter = if (v) ColorMatrixColorFilter(
                ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)),
            ) else null
            pagePaint.color = if (v) 0xFF151515.toInt() else Color.WHITE
            invalidate()
        }

    // ---------- document (renderer lives on the worker thread)
    private val worker = HandlerThread("pdf-render").apply { start() }
    private val workHandler = Handler(worker.looper)
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var docGen = 0

    var pageCount = 0
        private set
    private var pw = FloatArray(0)
    private var ph = FloatArray(0)
    private var tops = FloatArray(0)
    private var heights = FloatArray(0)
    private var totalH = 0f
    private var startPage = 0
    private var laidOut = false

    // ---------- view state
    private var zoom = 1f
    private var sx = 0f
    private var sy = 0f
    var currentPage = 0
        private set

    // ---------- page pictures
    private class PageBmp(val bmp: Bitmap, val width: Int)
    private val cache = object : LruCache<Int, PageBmp>(cacheBytes()) {
        override fun sizeOf(key: Int, value: PageBmp) = value.bmp.byteCount
    }
    private val queue = ArrayList<Int>()
    @Volatile private var queueWidth = 0
    @Volatile private var rendering = -1
    private val pumpPosted = AtomicBoolean(false)
    private var measureNext = 1

    private class Detail(val bmp: Bitmap, val zoom: Float, val sx: Float, val sy: Float)
    private var detail: Detail? = null
    private var detailGen = 0
    @Volatile private var detailJob: DetailJob? = null
    private class DetailJob(val gen: Int, val doc: Int, val w: Int, val h: Int, val zoom: Float, val sx: Float, val sy: Float, val pages: IntArray, val rects: FloatArray)

    // ---------- marks
    val marks = ArrayList<PdfMark>()
    private sealed class Op {
        class Add(val m: PdfMark) : Op()
        class Remove(val list: List<PdfMark>) : Op()
        class Edit(val m: PdfMark, val before: PdfMark.Snap, val after: PdfMark.Snap) : Op()
    }
    private val undoStack = ArrayList<Op>()
    private val redoStack = ArrayList<Op>()
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val hasChanges get() = marks.isNotEmpty()

    var tool = PdfTool.HIGHLIGHTER
        set(v) {
            field = v
            clearSelection()
            if (v == PdfTool.PEN || v == PdfTool.ERASER) selectObject(null)
            invalidate()
        }
    var penColor = Color.BLACK
    var highlightColor = 0xFFFFD43B.toInt()
    var shapeColor = 0xFFE03131.toInt()
    var textColor = Color.BLACK
    var textSize = 0.028f
    var textBold = false
    var penWidth = 0.004f
    var highlightWidth = 0.022f
    var shapeKind = PdfMark.BOX

    private val locked get() = tool == PdfTool.PEN || tool == PdfTool.ERASER || tool == PdfTool.SHAPE

    private var drawPage = -1
    private val drawPts = ArrayList<Float>()
    private var drawing = false
    private var drawKind = PdfMark.PEN
    private var multi = false
    private var lastFx = 0f
    private var lastFy = 0f
    private val erased = ArrayList<PdfMark>()

    // ---------- selectedMark object (text box / picture / shape)
    var selectedMark: PdfMark? = null
        private set
    private var objMode = 0 // 1 move, 2 resize
    private var objBefore: PdfMark.Snap? = null
    private var objDownX = 0f
    private var objDownY = 0f
    private var objMoved = false

    // ---------- text selection (search hits, highlighter drag)
    private class Sel(val page: Int, val chars: List<PdfChar>, var a: Int, var b: Int)
    private var sel: Sel? = null
    private var dragHandle = 0
    private val textCache = HashMap<Int, List<PdfChar>>()
    private val textExec = Executors.newSingleThreadExecutor()

    // highlighter press-and-drag: 0 off, 1 waiting for text, 2 over text, 3 free stroke
    private var hlState = 0
    private var hlUp = false
    private var hlAnchorA = 0
    private var hlAnchorB = 0
    private var hlX = 0f
    private var hlY = 0f
    /** The highlight just made with press-and-drag (for Copy / Remove). */
    var lastHighlight: PdfMark? = null
        private set
    private var lastHighlightText: String? = null

    // ---------- fast-scroll thumb
    private var lastMove = 0L
    private var thumbDrag = false
    private var thumbGrab = 0f

    // ---------- paints
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pagePaint = Paint().apply { color = Color.WHITE }
    private val renderPaint = Paint().apply { color = Color.WHITE }
    private val edgePaint = Paint().apply { color = 0x22000000; style = Paint.Style.STROKE; strokeWidth = 1f }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selPaint = Paint().apply { color = 0x553D7CFF }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3D7CFF.toInt() }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3D7CFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.5f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(8f * resources.displayMetrics.density, 5f * resources.displayMetrics.density), 0f)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC555555.toInt() }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC222222.toInt() }
    private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 13 * dp; textAlign = Paint.Align.CENTER
    }
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()
    private val head = FloatArray(4)

    private val scroller = OverScroller(context)
    private var scaledThisGesture = false

    // ======================================================================= open / close

    fun open(uri: Uri, page: Int) {
        val gen = ++docGen
        startPage = page
        laidOut = false
        workHandler.post {
            closeRenderer()
            try {
                val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Can't read the file")
                val r = PdfRenderer(fd)
                pfd = fd
                renderer = r
                val n = r.pageCount
                var w0 = 612f
                var h0 = 792f
                if (n > 0) r.openPage(0).use { w0 = it.width.toFloat(); h0 = it.height.toFloat() }
                measureNext = 1
                post { if (gen == docGen) onDocument(n, w0, h0) }
                kick()
            } catch (t: Throwable) {
                post { if (gen == docGen) listener?.onOpenFailed(t) }
            }
        }
    }

    /** Opens the file again (after saving), keeping the page. */
    fun reload(uri: Uri) {
        cache.evictAll()
        detail = null
        textCache.clear()
        clearSelection()
        selectObject(null)
        lastHighlight = null
        marks.clear(); undoStack.clear(); redoStack.clear()
        open(uri, currentPage)
        listener?.onMarksChanged()
    }

    private fun closeRenderer() {
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
        renderer = null
        pfd = null
    }

    private fun onDocument(n: Int, w0: Float, h0: Float) {
        pageCount = n
        pw = FloatArray(n) { w0 }
        ph = FloatArray(n) { h0 }
        cache.evictAll()
        detail = null
        relayout(keepAnchor = false)
        listener?.onOpened(n)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        docGen++
        workHandler.post { closeRenderer() }
        worker.quitSafely()
        textExec.shutdown()
    }

    // ======================================================================= layout

    private val fitW get() = width - 2 * margin
    private val unit get() = fitW * zoom

    private fun relayout(keepAnchor: Boolean) {
        if (width == 0 || pageCount == 0) return
        val anchorPage = if (keepAnchor && laidOut && tops.size == pageCount) pageAtY(sy / zoom) else -1
        val anchorFrac = if (anchorPage >= 0) ((sy / zoom) - tops[anchorPage]) / max(1f, heights[anchorPage]) else 0f
        if (tops.size != pageCount) { tops = FloatArray(pageCount); heights = FloatArray(pageCount) }
        var y = gap
        for (i in 0 until pageCount) {
            tops[i] = y
            heights[i] = fitW * ph[i] / max(1f, pw[i])
            y += heights[i] + gap
        }
        totalH = y
        if (anchorPage >= 0) {
            sy = (tops[anchorPage] + anchorFrac * heights[anchorPage]) * zoom
        } else if (!laidOut) {
            val p = startPage.coerceIn(0, pageCount - 1)
            sy = (tops[p] - gap) * zoom
            laidOut = true
        }
        clamp()
        detail = null
        updatePage()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) { cache.evictAll(); detail = null }
        relayout(keepAnchor = true)
    }

    private val maxSx get() = max(0f, width * zoom - width)
    private val maxSy get() = max(0f, totalH * zoom - height)

    private fun clamp() {
        sx = sx.coerceIn(0f, maxSx)
        sy = sy.coerceIn(0f, maxSy)
    }

    private fun pageAtY(y: Float): Int {
        if (pageCount == 0) return -1
        var lo = 0
        var hi = pageCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (tops[mid] <= y) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun updatePage() {
        if (pageCount == 0) return
        val p = pageAtY((sy + height / 2f) / zoom).coerceIn(0, pageCount - 1)
        if (p != currentPage) {
            currentPage = p
            listener?.onPageChanged(p, pageCount)
        }
    }

    private fun pageRect(i: Int, out: RectF) {
        val l = margin * zoom - sx
        val t = tops[i] * zoom - sy
        out.set(l, t, l + fitW * zoom, t + heights[i] * zoom)
    }

    /** Screen point → page index and page coordinates. Returns -1 if not on a page. */
    private fun toPage(x: Float, y: Float, out: FloatArray, allowOutside: Boolean = false): Int {
        if (pageCount == 0) return -1
        val ly = (y + sy) / zoom
        var p = pageAtY(ly)
        if (p + 1 < pageCount && ly > tops[p] + heights[p] + gap / 2) p += 1
        val lx = (x + sx) / zoom
        out[0] = (lx - margin) / fitW
        out[1] = (ly - tops[p]) / fitW
        if (!allowOutside && (out[0] < 0f || out[0] > 1f)) return -1
        return p
    }

    /** Page coordinates → screen. */
    private fun sxOf(u: Float) = margin * zoom - sx + u * unit
    private fun syOf(page: Int, v: Float) = tops[page] * zoom - sy + v * unit

    fun goToPage(p: Int) {
        if (pageCount == 0) return
        scroller.forceFinished(true)
        sy = (tops[p.coerceIn(0, pageCount - 1)] - gap) * zoom
        clamp(); updatePage(); scheduleDetail(); invalidate()
    }

    // ======================================================================= drawing

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(backdrop)
        if (pageCount == 0 || tops.size != pageCount) return
        val first = pageAtY(sy / zoom)
        val last = pageAtY((sy + height) / zoom)
        val want = ArrayList<Int>()
        val r = tmpRect
        val bw = fitW.toInt().coerceAtLeast(1)
        for (i in first..last) {
            pageRect(i, r)
            canvas.drawRect(r, pagePaint)
            val pb = cache.get(i)
            if (pb != null) {
                canvas.drawBitmap(pb.bmp, null, r, bmpPaint)
                if (pb.width != bw) want.add(i)
            } else want.add(i)
            canvas.drawRect(r, edgePaint)
        }
        val d = detail
        if (d != null && zoom > 1.05f) {
            canvas.save()
            canvas.translate(-sx, -sy)
            val k = zoom / d.zoom
            canvas.scale(k, k)
            canvas.translate(d.sx, d.sy)
            canvas.drawBitmap(d.bmp, 0f, 0f, bmpPaint)
            canvas.restore()
        }
        for (i in first..last) drawMarks(canvas, i)
        drawSelection(canvas)
        drawSelectedBox(canvas)
        if (last + 1 < pageCount && cache.get(last + 1) == null) want.add(last + 1)
        if (first - 1 >= 0 && cache.get(first - 1) == null) want.add(first - 1)
        request(want, bw)
        drawThumb(canvas)
    }

    /** Dark ink is shown light on dark pages. */
    private fun shown(c: Int): Int {
        if (!darkPages) return c
        val lum = (0.3f * Color.red(c) + 0.59f * Color.green(c) + 0.11f * Color.blue(c)) / 255f
        return if (lum < 0.3f) (c and 0xFF000000.toInt()) or (0xFFFFFF - (c and 0xFFFFFF)) else c
    }

    private fun drawMarks(canvas: Canvas, i: Int) {
        val r = tmpRect
        pageRect(i, r)
        val s = unit
        canvas.save()
        canvas.clipRect(r)
        // vector marks in page units
        canvas.save()
        canvas.translate(r.left, r.top)
        canvas.scale(s, s)
        for (m in marks) if (m.page == i && !m.isObject) drawStroke(canvas, m)
        for (m in marks) if (m.page == i && m.isShape) drawShape(canvas, m.kind, m.pts, m.color, m.width)
        if (drawing && drawPage == i && drawPts.size >= 2) {
            when {
                tool == PdfTool.SHAPE -> if (drawPts.size >= 4) drawShape(canvas, shapeKind, drawPts.toFloatArray(), shapeColor, penWidth)
                drawKind == PdfMark.HIGHLIGHTER -> {
                    inkPaint.color = withAlpha(highlightColor, 0x70); inkPaint.strokeWidth = highlightWidth
                    canvas.drawPath(buildPath(drawPts.toFloatArray()), inkPaint)
                }
                tool == PdfTool.PEN -> {
                    inkPaint.color = shown(penColor); inkPaint.strokeWidth = penWidth
                    canvas.drawPath(buildPath(drawPts.toFloatArray()), inkPaint)
                }
            }
        }
        canvas.restore()
        // pictures and text boxes in screen pixels (sharp at every zoom)
        for (m in marks) if (m.page == i && (m.kind == PdfMark.IMAGE || m.kind == PdfMark.TEXT)) drawObject(canvas, m, r, s)
        canvas.restore()
    }

    private fun drawStroke(canvas: Canvas, m: PdfMark) {
        if (m.kind == PdfMark.RECTS) {
            fillPaint.color = withAlpha(m.color, 0x66)
            var k = 0
            while (k + 3 < m.pts.size) {
                canvas.drawRect(m.pts[k], m.pts[k + 1], m.pts[k + 2], m.pts[k + 3], fillPaint)
                k += 4
            }
            return
        }
        val path = m.path ?: buildPath(m.pts).also { m.path = it }
        inkPaint.color = if (m.kind == PdfMark.HIGHLIGHTER) withAlpha(m.color, 0x70) else shown(m.color)
        inkPaint.strokeWidth = m.width
        canvas.drawPath(path, inkPaint)
    }

    private fun drawShape(canvas: Canvas, kind: Int, p: FloatArray, color: Int, w: Float) {
        if (p.size < 4) return
        inkPaint.color = shown(color)
        inkPaint.strokeWidth = w
        val x1 = p[0]; val y1 = p[1]; val x2 = p[2]; val y2 = p[3]
        when (kind) {
            PdfMark.LINE -> canvas.drawLine(x1, y1, x2, y2, inkPaint)
            PdfMark.BOX -> canvas.drawRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2), inkPaint)
            PdfMark.CIRCLE -> canvas.drawOval(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2), inkPaint)
            PdfMark.ARROW -> {
                canvas.drawLine(x1, y1, x2, y2, inkPaint)
                pdfArrowHead(x1, y1, x2, y2, max(w * 5f, 0.025f), head)
                canvas.drawLine(x2, y2, head[0], head[1], inkPaint)
                canvas.drawLine(x2, y2, head[2], head[3], inkPaint)
            }
        }
    }

    private fun drawObject(canvas: Canvas, m: PdfMark, page: RectF, s: Float) {
        val l = page.left + m.pts[0] * s
        val t = page.top + m.pts[1] * s
        if (m.kind == PdfMark.IMAGE) {
            val b = m.image ?: return
            tmpRect2.set(l, t, page.left + m.pts[2] * s, page.top + m.pts[3] * s)
            canvas.drawBitmap(b, null, tmpRect2, imgPaint)
            return
        }
        val color = shown(m.color)
        val key = "${s.toInt()}|${m.text}|${m.bold}|${m.textSize}|$color|${m.pts[2] - m.pts[0]}"
        val lay = if (m.layout != null && m.layoutKey == key) m.layout!! else pdfTextLayout(m, s, color).also { m.layout = it; m.layoutKey = key }
        m.pts[3] = m.pts[1] + lay.height / s
        canvas.save()
        canvas.translate(l, t)
        lay.draw(canvas)
        canvas.restore()
    }

    private fun drawSelectedBox(canvas: Canvas) {
        val m = selectedMark ?: return
        if (m.page !in 0 until pageCount) return
        m.bounds(tmpRect2)
        val pad = 4 * dp
        val l = sxOf(tmpRect2.left) - pad
        val t = syOf(m.page, tmpRect2.top) - pad
        val r = sxOf(tmpRect2.right) + pad
        val b = syOf(m.page, tmpRect2.bottom) + pad
        canvas.drawRect(l, t, r, b, boxPaint)
        val (hx, hy) = handlePos(m)
        canvas.drawCircle(hx, hy, 8 * dp, handlePaint)
    }

    /** Screen position of the resize handle. */
    private fun handlePos(m: PdfMark): Pair<Float, Float> {
        if (m.isShape) return sxOf(m.pts[2]) to syOf(m.page, m.pts[3])
        val pad = 4 * dp
        return (sxOf(m.pts[2]) + pad) to (syOf(m.page, m.pts[3]) + pad)
    }

    private fun buildPath(p: FloatArray): Path {
        val path = Path()
        if (p.size < 2) return path
        path.moveTo(p[0], p[1])
        if (p.size == 2) { path.lineTo(p[0] + 0.0001f, p[1]); return path }
        var k = 2
        while (k + 1 < p.size) {
            val px = p[k - 2]; val py = p[k - 1]
            val cx = p[k]; val cy = p[k + 1]
            path.quadTo(px, py, (px + cx) / 2, (py + cy) / 2)
            k += 2
        }
        path.lineTo(p[p.size - 2], p[p.size - 1])
        return path
    }

    private fun drawSelection(canvas: Canvas) {
        val s = sel ?: return
        val r = tmpRect
        pageRect(s.page, r)
        val k = unit
        if (hlState == 2) selPaint.color = withAlpha(highlightColor, 0x77) else selPaint.color = 0x553D7CFF
        for (i in s.a..s.b) {
            val c = s.chars[i]
            if (!c.real) continue
            canvas.drawRect(r.left + c.l * k, r.top + c.t * k, r.left + c.r * k, r.top + c.b * k, selPaint)
        }
        if (hlState != 0) return
        val ca = s.chars[s.a]
        val cb = s.chars[s.b]
        val rad = 9 * dp
        canvas.drawCircle(r.left + ca.l * k, r.top + ca.b * k + rad, rad, handlePaint)
        canvas.drawRect(r.left + ca.l * k - 1.5f * dp, r.top + ca.t * k, r.left + ca.l * k + 1.5f * dp, r.top + ca.b * k + rad, handlePaint)
        canvas.drawCircle(r.left + cb.r * k, r.top + cb.b * k + rad, rad, handlePaint)
        canvas.drawRect(r.left + cb.r * k - 1.5f * dp, r.top + cb.t * k, r.left + cb.r * k + 1.5f * dp, r.top + cb.b * k + rad, handlePaint)
    }

    private fun thumbVisible() = thumbDrag || SystemClock.uptimeMillis() - lastMove < 1400
    private val thumbH get() = 44 * dp
    private fun thumbTop(): Float = if (maxSy <= 0f) 0f else sy / maxSy * (height - thumbH)
    private val thumbOnLeft get() = false

    private fun drawThumb(canvas: Canvas) {
        if (pageCount == 0 || !thumbVisible()) return
        val label = "${currentPage + 1} / $pageCount"
        val tw = labelText.measureText(label) + 20 * dp
        val cy = height - 34 * dp
        canvas.drawRoundRect(width / 2f - tw / 2, cy - 14 * dp, width / 2f + tw / 2, cy + 14 * dp, 14 * dp, 14 * dp, labelBg)
        canvas.drawText(label, width / 2f, cy + 4.5f * dp, labelText)
        if (pageCount > 3 && maxSy > height * 2) {
            val t = thumbTop()
            val x = if (thumbOnLeft) 3 * dp else width - 9 * dp
            canvas.drawRoundRect(x, t, x + 6 * dp, t + thumbH, 3 * dp, 3 * dp, thumbPaint)
        }
        postInvalidateDelayed(300)
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    // ======================================================================= worker

    private fun cacheBytes(): Int {
        val max = Runtime.getRuntime().maxMemory()
        return (max / 5).coerceAtMost(160L * 1024 * 1024).toInt()
    }

    private fun request(pages: List<Int>, width: Int) {
        synchronized(queue) {
            queue.clear()
            for (p in pages) if (p != rendering) queue.add(p)
            queueWidth = width
        }
        if (pages.isNotEmpty()) kick()
    }

    private fun kick() {
        if (pumpPosted.compareAndSet(false, true)) workHandler.post(pump)
    }

    private val pump = Runnable {
        pumpPosted.set(false)
        val r = renderer ?: return@Runnable
        val gen = docGen
        val p = synchronized(queue) { if (queue.isEmpty()) -1 else queue.removeAt(0).also { rendering = it } }
        if (p >= 0) {
            val w = queueWidth
            val out = runCatching {
                r.openPage(p).use { page ->
                    val pwPt = page.width.toFloat()
                    val phPt = page.height.toFloat()
                    val h = (w * phPt / pwPt).toInt().coerceIn(1, w * 6)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Triple(bmp, pwPt, phPt)
                }
            }.getOrNull()
            post {
                rendering = -1
                if (gen == docGen && out != null) {
                    cache.put(p, PageBmp(out.first, w))
                    setSize(p, out.second, out.third)
                    invalidate()
                }
            }
            kick()
            return@Runnable
        }
        val job = detailJob
        if (job != null) {
            detailJob = null
            val bmp = runCatching { renderDetail(r, job) }.getOrNull()
            post {
                if (bmp != null && job.gen == detailGen && job.doc == docGen) {
                    detail = Detail(bmp, job.zoom, job.sx, job.sy)
                    invalidate()
                }
            }
            kick()
            return@Runnable
        }
        if (measureNext < r.pageCount) {
            val from = measureNext
            val to = min(r.pageCount, from + 25)
            val sizes = FloatArray((to - from) * 2)
            for (i in from until to) {
                runCatching { r.openPage(i).use { sizes[(i - from) * 2] = it.width.toFloat(); sizes[(i - from) * 2 + 1] = it.height.toFloat() } }
            }
            measureNext = to
            post {
                if (gen != docGen) return@post
                var changed = false
                for (i in from until to) {
                    val w = sizes[(i - from) * 2]
                    val h = sizes[(i - from) * 2 + 1]
                    if (w > 0 && i < pageCount && (w != pw[i] || h != ph[i])) { pw[i] = w; ph[i] = h; changed = true }
                }
                if (changed) relayout(keepAnchor = true)
            }
            kick()
        }
    }

    private fun setSize(p: Int, w: Float, h: Float) {
        if (p >= pageCount) return
        if (w != pw[p] || h != ph[p]) {
            pw[p] = w; ph[p] = h
            relayout(keepAnchor = true)
        }
    }

    private fun renderDetail(r: PdfRenderer, job: DetailJob): Bitmap {
        val bmp = Bitmap.createBitmap(job.w, job.h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val clip = Rect()
        val m = Matrix()
        for (k in job.pages.indices) {
            val l = job.rects[k * 4]; val t = job.rects[k * 4 + 1]
            val rr = job.rects[k * 4 + 2]; val b = job.rects[k * 4 + 3]
            clip.set(max(0, l.toInt()), max(0, t.toInt()), min(job.w, rr.toInt() + 1), min(job.h, b.toInt() + 1))
            if (clip.isEmpty) continue
            c.drawRect(clip, renderPaint)
            r.openPage(job.pages[k]).use { page ->
                m.reset()
                m.setScale((rr - l) / page.width, (b - t) / page.height)
                m.postTranslate(l, t)
                page.render(bmp, clip, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
        return bmp
    }

    private val detailRunnable = Runnable { requestDetail() }

    private fun scheduleDetail() {
        removeCallbacks(detailRunnable)
        if (zoom > 1.05f) postDelayed(detailRunnable, 140)
    }

    private fun requestDetail() {
        if (pageCount == 0 || width == 0 || height == 0 || zoom <= 1.05f) return
        if (!scroller.isFinished) { scheduleDetail(); return }
        val first = pageAtY(sy / zoom)
        val last = pageAtY((sy + height) / zoom)
        val pages = (first..last).toList().toIntArray()
        val rects = FloatArray(pages.size * 4)
        val r = RectF()
        pages.forEachIndexed { k, i ->
            pageRect(i, r)
            rects[k * 4] = r.left; rects[k * 4 + 1] = r.top; rects[k * 4 + 2] = r.right; rects[k * 4 + 3] = r.bottom
        }
        detailJob = DetailJob(++detailGen, docGen, width, height, zoom, sx, sy, pages, rects)
        kick()
    }

    // ======================================================================= gestures

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (hlState != 0) return true
            scrollByPx(dx, dy)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (scaledThisGesture || hlState != 0) return false
            scroller.fling(sx.toInt(), sy.toInt(), -vx.toInt(), -vy.toInt(), 0, maxSx.toInt(), 0, maxSy.toInt())
            postInvalidateOnAnimation()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            animateZoom(if (zoom < 1.6f) 2.5f else 1f, e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (scaledThisGesture) return
            if (tool == PdfTool.HIGHLIGHTER) startHighlight(e.x, e.y) else startSelection(e.x, e.y)
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTapAt(e.x, e.y)
            return true
        }
    })

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            if (hlState != 0) return false
            scaledThisGesture = true
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomAround((zoom * d.scaleFactor).coerceIn(1f, 8f), d.focusX, d.focusY)
            return true
        }

        override fun onScaleEnd(d: ScaleGestureDetector) {
            scheduleDetail()
        }
    }).apply { isQuickScaleEnabled = false }

    private fun scrollByPx(dx: Float, dy: Float) {
        sx += dx; sy += dy
        clamp()
        moved()
    }

    private fun moved() {
        lastMove = SystemClock.uptimeMillis()
        updatePage()
        scheduleDetail()
        invalidate()
    }

    private fun zoomAround(nz: Float, fx: Float, fy: Float) {
        val bx = (fx + sx) / zoom
        val by = (fy + sy) / zoom
        zoom = nz
        sx = bx * zoom - fx
        sy = by * zoom - fy
        clamp()
        moved()
    }

    private fun animateZoom(target: Float, fx: Float, fy: Float) {
        val from = zoom
        val start = SystemClock.uptimeMillis()
        val step = object : Runnable {
            override fun run() {
                val t = ((SystemClock.uptimeMillis() - start) / 220f).coerceIn(0f, 1f)
                val e = 1 - (1 - t) * (1 - t)
                zoomAround(from + (target - from) * e, fx, fy)
                if (t < 1f) postOnAnimation(this) else scheduleDetail()
            }
        }
        postOnAnimation(step)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            sx = scroller.currX.toFloat()
            sy = scroller.currY.toFloat()
            clamp()
            lastMove = SystemClock.uptimeMillis()
            updatePage()
            if (scroller.isFinished) scheduleDetail()
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pageCount == 0) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            scaledThisGesture = false
            listener?.onTouchStart()
        }
        if (thumbTouch(e)) return true
        if (objectTouch(e)) return true
        if (handleTouch(e)) return true
        scaler.onTouchEvent(e)
        if (locked) {
            drawTouch(e)
            return true
        }
        gestures.onTouchEvent(e)
        if (hlState != 0) highlightTouch(e)
        return true
    }

    // ---------- taps
    private fun onTapAt(x: Float, y: Float) {
        val hit = objectAt(x, y)
        if (hit != null) {
            if (hit === selectedMark && hit.kind == PdfMark.TEXT) listener?.onEditText(hit) else selectObject(hit)
            return
        }
        if (selectedMark != null) { selectObject(null); return }
        if (sel != null) { clearSelection(); return }
        if (tool == PdfTool.TEXT) {
            val pt = FloatArray(2)
            val p = toPage(x, y, pt)
            if (p >= 0) listener?.onRequestText(p, pt[0], pt[1])
            return
        }
        listener?.onTap()
    }

    private fun objectAt(x: Float, y: Float): PdfMark? {
        val pad = 10 * dp
        for (i in marks.indices.reversed()) {
            val m = marks[i]
            if (!m.isObject || m.page !in 0 until pageCount) continue
            m.bounds(tmpRect2)
            val l = sxOf(tmpRect2.left) - pad; val r = sxOf(tmpRect2.right) + pad
            val t = syOf(m.page, tmpRect2.top) - pad; val b = syOf(m.page, tmpRect2.bottom) + pad
            if (x in l..r && y in t..b) {
                if (m.kind == PdfMark.LINE || m.kind == PdfMark.ARROW) {
                    // near the line itself
                    val ax = sxOf(m.pts[0]); val ay = syOf(m.page, m.pts[1]); val bx = sxOf(m.pts[2]); val by = syOf(m.page, m.pts[3])
                    if (segDist(x, y, ax, ay, bx, by) > 18 * dp) continue
                }
                return m
            }
        }
        return null
    }

    private fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val vx = bx - ax; val vy = by - ay
        val len = vx * vx + vy * vy
        val t = if (len > 0f) (((px - ax) * vx + (py - ay) * vy) / len).coerceIn(0f, 1f) else 0f
        return hypot(ax + t * vx - px, ay + t * vy - py)
    }

    fun selectObject(m: PdfMark?) {
        if (selectedMark === m) return
        selectedMark = m
        invalidate()
        listener?.onObjectSelected(m)
    }

    // ---------- moving / resizing the selectedMark object
    private fun objectTouch(e: MotionEvent): Boolean {
        val m = selectedMark ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val (hx, hy) = handlePos(m)
                objMode = when {
                    hypot(e.x - hx, e.y - hy) < 28 * dp -> 2
                    objectAt(e.x, e.y) === m -> 1
                    else -> 0
                }
                if (objMode == 0) return false
                scroller.forceFinished(true)
                objBefore = m.snap()
                objDownX = e.x; objDownY = e.y
                objMoved = false
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (objMode != 0) { finishObjectDrag(m); return false }
            MotionEvent.ACTION_MOVE -> if (objMode != 0) {
                val dx = (e.x - objDownX) / unit
                val dy = (e.y - objDownY) / unit
                if (!objMoved && hypot(e.x - objDownX, e.y - objDownY) < 6 * dp) return true
                objMoved = true
                val b = objBefore!!.pts
                val p = b.copyOf()
                if (objMode == 1) {
                    var k = 0
                    while (k + 1 < p.size) { p[k] += dx; p[k + 1] += dy; k += 2 }
                } else when (m.kind) {
                    PdfMark.TEXT -> p[2] = max(p[0] + 0.06f, b[2] + dx)
                    PdfMark.IMAGE -> {
                        val ratio = (b[3] - b[1]) / max(0.0001f, b[2] - b[0])
                        val w = max(0.05f, b[2] - b[0] + dx)
                        p[2] = p[0] + w; p[3] = p[1] + w * ratio
                    }
                    else -> { p[2] = b[2] + dx; p[3] = b[3] + dy }
                }
                m.pts = p
                m.path = null
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (objMode != 0) {
                if (objMoved) finishObjectDrag(m)
                else if (objMode == 1 && m.kind == PdfMark.TEXT && e.actionMasked == MotionEvent.ACTION_UP) listener?.onEditText(m)
                objMode = 0
                return true
            }
        }
        return false
    }

    private fun finishObjectDrag(m: PdfMark) {
        val before = objBefore
        if (before != null && objMoved) push(Op.Edit(m, before, m.snap()))
        objMode = 0
        objMoved = false
        objBefore = null
    }

    // ---------- fast-scroll thumb
    private fun thumbTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (thumbVisible() && pageCount > 3 && maxSy > height * 2 && e.x > width - 36 * dp) {
                    val t = thumbTop()
                    if (e.y in (t - 24 * dp)..(t + thumbH + 24 * dp)) {
                        thumbDrag = true
                        thumbGrab = e.y - t
                        scroller.forceFinished(true)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> if (thumbDrag) {
                val t = (e.y - thumbGrab).coerceIn(0f, height - thumbH)
                sy = t / (height - thumbH) * maxSy
                clamp()
                moved()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (thumbDrag) {
                thumbDrag = false
                moved()
                return true
            }
        }
        return false
    }

    // ---------- selection handles (search hits)
    private fun handleTouch(e: MotionEvent): Boolean {
        val s = sel ?: return false
        if (hlState != 0) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = RectF()
                pageRect(s.page, r)
                val k = unit
                val rad = 9 * dp
                val ca = s.chars[s.a]; val cb = s.chars[s.b]
                val da = hypot(e.x - (r.left + ca.l * k), e.y - (r.top + ca.b * k + rad))
                val db = hypot(e.x - (r.left + cb.r * k), e.y - (r.top + cb.b * k + rad))
                val reach = 30 * dp
                dragHandle = when {
                    db < reach && db <= da -> 2
                    da < reach -> 1
                    else -> 0
                }
                return dragHandle != 0
            }
            MotionEvent.ACTION_MOVE -> if (dragHandle != 0) {
                val r = RectF()
                pageRect(s.page, r)
                val k = unit
                val i = nearestChar(s.chars, (e.x - r.left) / k, (e.y - 18 * dp - r.top) / k, Float.MAX_VALUE)
                if (i >= 0) {
                    if (dragHandle == 1) { s.a = i; if (s.a > s.b) { s.a = s.b; s.b = i; dragHandle = 2 } }
                    else { s.b = i; if (s.b < s.a) { s.b = s.a; s.a = i; dragHandle = 1 } }
                    trimSelection(s)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragHandle != 0) {
                dragHandle = 0
                listener?.onSelectionChanged(selectedText())
                return true
            }
        }
        return false
    }

    private fun trimSelection(s: Sel) {
        while (s.a < s.b && !s.chars[s.a].real) s.a++
        while (s.b > s.a && !s.chars[s.b].real) s.b--
    }

    private fun wordRange(chars: List<PdfChar>, i: Int): IntArray {
        var a = i
        var b = i
        if (chars[i].c.isLetterOrDigit()) {
            while (a > 0 && chars[a - 1].real && chars[a - 1].c.isLetterOrDigit()) a--
            while (b < chars.size - 1 && chars[b + 1].real && chars[b + 1].c.isLetterOrDigit()) b++
        }
        return intArrayOf(a, b)
    }

    private fun startSelection(x: Float, y: Float) {
        val pt = FloatArray(2)
        val p = toPage(x, y, pt)
        if (p < 0) return
        withText(p) { chars ->
            val i = nearestChar(chars, pt[0], pt[1], 0.04f)
            if (i < 0) return@withText
            val w = wordRange(chars, i)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            sel = Sel(p, chars, w[0], w[1])
            invalidate()
            listener?.onSelectionChanged(selectedText())
        }
    }

    // ---------- highlighter: press and hold, then drag over the text
    private fun startHighlight(x: Float, y: Float) {
        val pt = FloatArray(2)
        val p = toPage(x, y, pt)
        if (p < 0) return
        selectObject(null)
        sel = null
        hlState = 1
        hlUp = false
        hlX = x; hlY = y
        drawPage = p
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        withText(p) { chars ->
            if (hlState != 1) return@withText
            val i = nearestChar(chars, pt[0], pt[1], 0.03f)
            if (i < 0) {
                // no text here (scanned page): draw a free highlighter line instead
                hlState = 3
                drawKind = PdfMark.HIGHLIGHTER
                drawPts.clear(); drawPts.add(pt[0]); drawPts.add(pt[1])
                drawing = true
            } else {
                val w = wordRange(chars, i)
                hlAnchorA = w[0]; hlAnchorB = w[1]
                sel = Sel(p, chars, w[0], w[1])
                hlState = 2
                extendHighlight(hlX, hlY)
            }
            invalidate()
            if (hlUp) finishHighlight()
        }
    }

    private fun extendHighlight(x: Float, y: Float) {
        val s = sel ?: return
        val r = RectF()
        pageRect(s.page, r)
        val i = nearestChar(s.chars, (x - r.left) / unit, (y - r.top) / unit, Float.MAX_VALUE)
        if (i < 0) return
        if (i < hlAnchorA) { s.a = i; s.b = hlAnchorB } else { s.a = hlAnchorA; s.b = max(i, hlAnchorB) }
        trimSelection(s)
        invalidate()
    }

    private fun highlightTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                hlX = e.x; hlY = e.y
                when (hlState) {
                    2 -> extendHighlight(e.x, e.y)
                    3 -> { addDrawPoint(e.x, e.y, FloatArray(2)); invalidate() }
                }
            }
            MotionEvent.ACTION_UP -> {
                hlUp = true
                if (hlState != 1) finishHighlight()
            }
            MotionEvent.ACTION_CANCEL -> {
                hlState = 0; sel = null; drawing = false; drawPts.clear(); invalidate()
            }
        }
    }

    private fun finishHighlight() {
        when (hlState) {
            2 -> {
                val s = sel
                hlState = 0
                if (s != null) {
                    val text = selText(s)
                    val m = rectsMark(s, highlightColor)
                    sel = null
                    if (m != null) {
                        add(m)
                        lastHighlight = m
                        lastHighlightText = text
                        listener?.onHighlightMade(text)
                    }
                }
            }
            3 -> {
                hlState = 0
                if (drawPts.size >= 2) add(PdfMark(drawPage, PdfMark.HIGHLIGHTER, highlightColor, highlightWidth, drawPts.toFloatArray()))
                drawing = false
                drawPts.clear()
            }
            else -> hlState = 0
        }
        invalidate()
    }

    /** Copy text of the highlight just made. */
    fun lastHighlightText(): String? = lastHighlightText

    fun removeLastHighlight() {
        val m = lastHighlight ?: return
        if (marks.remove(m)) push(Op.Remove(listOf(m)))
        dismissHighlight()
        invalidate()
    }

    fun dismissHighlight() {
        lastHighlight = null
        lastHighlightText = null
        listener?.onHighlightMade(null)
    }

    private fun nearestChar(chars: List<PdfChar>, u: Float, v: Float, limit: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in chars.indices) {
            val c = chars[i]
            if (!c.real) continue
            val dx = if (u < c.l) c.l - u else if (u > c.r) u - c.r else 0f
            val dy = if (v < c.t) c.t - v else if (v > c.b) v - c.b else 0f
            val d = dx + dy * 2.5f
            if (d < bestD) { bestD = d; best = i }
        }
        return if (bestD <= limit) best else -1
    }

    private fun withText(p: Int, then: (List<PdfChar>) -> Unit) {
        textCache[p]?.let { then(it); return }
        val src = textSource ?: return then(emptyList())
        listener?.onTextLoading(true)
        val gen = docGen
        runCatching {
            textExec.execute {
                val chars = runCatching { src(p) }.getOrDefault(emptyList())
                post {
                    listener?.onTextLoading(false)
                    if (gen != docGen) return@post
                    textCache[p] = chars
                    then(chars)
                }
            }
        }
    }

    fun clearSelection() {
        if (sel != null) {
            sel = null
            invalidate()
            listener?.onSelectionChanged(null)
        }
    }

    private fun selText(s: Sel): String {
        val sb = StringBuilder()
        for (i in s.a..s.b) sb.append(s.chars[i].c)
        return sb.toString().trim()
    }

    fun selectedText(): String? = sel?.let { selText(it) }

    /** Shows a search hit: selects it and scrolls it into view. */
    fun showMatch(page: Int, chars: List<PdfChar>, a: Int, b: Int) {
        if (page !in 0 until pageCount || a !in chars.indices || b !in chars.indices) return
        textCache[page] = chars
        sel = Sel(page, chars, a, b)
        val c = chars[a]
        val y = (tops[page] + c.t * fitW) * zoom
        val x = (margin + c.l * fitW) * zoom
        scroller.forceFinished(true)
        sy = y - height / 3f
        if (x - sx < 0 || x - sx > width - 40 * dp) sx = x - width / 4f
        clamp()
        moved()
    }

    private fun rectsMark(s: Sel, color: Int): PdfMark? {
        val rects = ArrayList<Float>()
        var l = 0f; var t = 0f; var r = 0f; var b = 0f
        var open = false
        for (i in s.a..s.b) {
            val c = s.chars[i]
            if (!c.real) continue
            if (open && abs(c.t - t) < (b - t) * 0.5f && c.l >= l - 0.001f) {
                r = max(r, c.r); b = max(b, c.b); t = min(t, c.t)
            } else {
                if (open) { rects.add(l); rects.add(t); rects.add(r); rects.add(b) }
                l = c.l; t = c.t; r = c.r; b = c.b
                open = true
            }
        }
        if (open) { rects.add(l); rects.add(t); rects.add(r); rects.add(b) }
        return if (rects.isEmpty()) null else PdfMark(s.page, PdfMark.RECTS, color, 0f, rects.toFloatArray())
    }

    /** Turns the selectedMark text (search hit) into a highlight. */
    fun highlightSelection(color: Int) {
        val s = sel ?: return
        rectsMark(s, color)?.let { add(it) }
        clearSelection()
    }

    // ---------- pen / eraser / shapes (page locked, two fingers move it)
    private fun drawTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multi = false
                scroller.forceFinished(true)
                selectObject(null)
                val pt = FloatArray(2)
                val p = toPage(e.x, e.y, pt, allowOutside = true)
                drawPage = p
                drawPts.clear()
                erased.clear()
                drawKind = PdfMark.PEN
                drawing = p >= 0
                if (drawing) {
                    when (tool) {
                        PdfTool.ERASER -> eraseAt(p, pt[0], pt[1])
                        PdfTool.SHAPE -> { drawPts.add(pt[0]); drawPts.add(pt[1]); drawPts.add(pt[0]); drawPts.add(pt[1]) }
                        else -> { drawPts.add(pt[0]); drawPts.add(pt[1]) }
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                drawPts.clear()
                drawing = false
                multi = true
                focus(e, -1)
            }
            MotionEvent.ACTION_POINTER_UP -> focus(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                if (multi) {
                    val fx = lastFx; val fy = lastFy
                    focus(e, -1)
                    scrollByPx(fx - lastFx, fy - lastFy)
                } else if (drawing) {
                    val pt = FloatArray(2)
                    if (tool == PdfTool.SHAPE) {
                        pagePoint(e.x, e.y, pt)
                        if (drawPts.size >= 4) { drawPts[2] = pt[0]; drawPts[3] = pt[1] }
                    } else {
                        for (h in 0 until e.historySize) addDrawPoint(e.getHistoricalX(h), e.getHistoricalY(h), pt)
                        addDrawPoint(e.x, e.y, pt)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (drawing) {
                    when (tool) {
                        PdfTool.ERASER -> {
                            if (erased.isNotEmpty()) push(Op.Remove(ArrayList(erased)))
                            erased.clear()
                        }
                        PdfTool.SHAPE -> if (drawPts.size >= 4 && hypot(drawPts[2] - drawPts[0], drawPts[3] - drawPts[1]) * unit > 12 * dp) {
                            val m = PdfMark(drawPage, shapeKind, shapeColor, penWidth, drawPts.toFloatArray())
                            add(m)
                            selectObject(m)
                        }
                        else -> if (drawPts.size >= 2) add(PdfMark(drawPage, PdfMark.PEN, penColor, penWidth, drawPts.toFloatArray()))
                    }
                }
                drawing = false
                drawPts.clear()
                scheduleDetail()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                drawing = false
                drawPts.clear()
                invalidate()
            }
        }
    }

    private fun focus(e: MotionEvent, skip: Int) {
        var x = 0f; var y = 0f; var n = 0
        for (i in 0 until e.pointerCount) {
            if (i == skip) continue
            x += e.getX(i); y += e.getY(i); n++
        }
        if (n > 0) { lastFx = x / n; lastFy = y / n }
    }

    private fun pagePoint(x: Float, y: Float, pt: FloatArray) {
        val r = RectF()
        pageRect(drawPage, r)
        pt[0] = (x - r.left) / unit
        pt[1] = (y - r.top) / unit
    }

    private fun addDrawPoint(x: Float, y: Float, pt: FloatArray) {
        if (drawPage < 0) return
        pagePoint(x, y, pt)
        if (tool == PdfTool.ERASER) { eraseAt(drawPage, pt[0], pt[1]); return }
        val n = drawPts.size
        if (n >= 2) {
            val dx = (pt[0] - drawPts[n - 2]) * unit
            val dy = (pt[1] - drawPts[n - 1]) * unit
            if (dx * dx + dy * dy < 2.5f * dp * 2.5f * dp) return
        }
        drawPts.add(pt[0]); drawPts.add(pt[1])
    }

    private fun eraseAt(page: Int, u: Float, v: Float) {
        val rad = 14 * dp / unit
        val hit = marks.filter { m -> m.page == page && hits(m, u, v, rad) }
        if (hit.isEmpty()) return
        marks.removeAll(hit.toSet())
        erased.addAll(hit)
        if (hit.any { it === selectedMark }) selectObject(null)
        invalidate()
        listener?.onMarksChanged()
    }

    private fun hits(m: PdfMark, u: Float, v: Float, rad: Float): Boolean {
        val p = m.pts
        if (m.kind == PdfMark.TEXT || m.kind == PdfMark.IMAGE || m.kind == PdfMark.BOX || m.kind == PdfMark.CIRCLE) {
            m.bounds(tmpRect2)
            return u >= tmpRect2.left - rad && u <= tmpRect2.right + rad && v >= tmpRect2.top - rad && v <= tmpRect2.bottom + rad
        }
        if (m.kind == PdfMark.RECTS) {
            var k = 0
            while (k + 3 < p.size) {
                if (u >= p[k] - rad && u <= p[k + 2] + rad && v >= p[k + 1] - rad && v <= p[k + 3] + rad) return true
                k += 4
            }
            return false
        }
        val reach = rad + m.width / 2
        var k = 0
        while (k + 1 < p.size) {
            if (abs(p[k] - u) < reach && abs(p[k + 1] - v) < reach) return true
            if (k + 3 < p.size && segDist(u, v, p[k], p[k + 1], p[k + 2], p[k + 3]) < reach) return true
            k += 2
        }
        return false
    }

    // ---------- text boxes and pictures
    fun addText(page: Int, u: Float, v: Float, text: String) {
        if (text.isBlank() || page !in 0 until pageCount) return
        val w = min(0.6f, 1f - u).coerceAtLeast(0.15f)
        val m = PdfMark(page, PdfMark.TEXT, textColor, 0f, floatArrayOf(u, v, u + w, v + textSize * 1.4f))
        m.text = text
        m.textSize = textSize
        m.bold = textBold
        add(m)
        selectObject(m)
    }

    /** Puts a picture in the middle of what is on screen. */
    fun addImage(bmp: Bitmap) {
        if (pageCount == 0) return
        val p = currentPage
        val ratio = bmp.height.toFloat() / max(1, bmp.width)
        val w = 0.5f
        val h = w * ratio
        val centerV = ((sy + height / 2f) / zoom - tops[p]) / fitW
        val centerU = ((sx + width / 2f) / zoom - margin) / fitW
        val u = (centerU - w / 2).coerceIn(0f, 1f - w)
        val v = (centerV - h / 2).coerceAtLeast(0f)
        val m = PdfMark(p, PdfMark.IMAGE, 0, 0f, floatArrayOf(u, v, u + w, v + h))
        m.image = bmp
        add(m)
        selectObject(m)
    }

    /** Changes the selectedMark object (text, colour, size, bold) with undo. */
    fun editSelected(change: (PdfMark) -> Unit) {
        val m = selectedMark ?: return
        val before = m.snap()
        change(m)
        m.layout = null
        m.path = null
        push(Op.Edit(m, before, m.snap()))
        invalidate()
    }

    fun deleteSelected() {
        val m = selectedMark ?: return
        marks.remove(m)
        push(Op.Remove(listOf(m)))
        selectObject(null)
        invalidate()
    }

    // ---------- undo / redo
    private fun add(m: PdfMark) {
        marks.add(m)
        push(Op.Add(m))
        invalidate()
    }

    private fun push(op: Op) {
        undoStack.add(op)
        redoStack.clear()
        listener?.onMarksChanged()
    }

    fun undo() {
        val op = undoStack.removeLastOrNull() ?: return
        when (op) {
            is Op.Add -> { marks.remove(op.m); if (selectedMark === op.m) selectObject(null) }
            is Op.Remove -> marks.addAll(op.list)
            is Op.Edit -> op.m.restore(op.before)
        }
        redoStack.add(op)
        invalidate()
        listener?.onMarksChanged()
    }

    fun redo() {
        val op = redoStack.removeLastOrNull() ?: return
        when (op) {
            is Op.Add -> marks.add(op.m)
            is Op.Remove -> { marks.removeAll(op.list.toSet()); if (op.list.any { it === selectedMark }) selectObject(null) }
            is Op.Edit -> op.m.restore(op.after)
        }
        undoStack.add(op)
        invalidate()
        listener?.onMarksChanged()
    }
}
