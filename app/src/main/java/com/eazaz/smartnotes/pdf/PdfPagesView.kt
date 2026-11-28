package com.eazaz.smartnotes.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Annotation tool in the reader. */
enum class PdfTool { NONE, PEN, HIGHLIGHTER, ERASER }

/**
 * A mark on a page. Coordinates are relative to the page *width* (x 0..1, y 0..height/width),
 * so pen strokes stay round at every zoom.
 * [kind] PEN/HIGHLIGHTER: [pts] = x,y pairs. RECTS (text highlight): [pts] = l,t,r,b quads.
 */
class PdfMark(val page: Int, val kind: Int, val color: Int, val width: Float, val pts: FloatArray) {
    var path: Path? = null

    companion object {
        const val PEN = 0
        const val HIGHLIGHTER = 1
        const val RECTS = 2
    }
}

/** One character of page text, relative to the page width like [PdfMark]. [real] = false for added spaces/line breaks. */
class PdfChar(val c: Char, val l: Float, val t: Float, val r: Float, val b: Float, val real: Boolean)

/**
 * The built-in PDF reader view, works on every phone (Android's own PdfRenderer):
 * continuous pages, fling scrolling, pinch / double-tap zoom with sharp re-rendering,
 * pan to every edge, fast-scroll thumb, long-press text selection with handles,
 * and pen / highlighter / eraser marks on any page (two fingers move the page while drawing).
 */
class PdfPagesView(context: Context) : View(context) {

    interface Listener {
        fun onOpened(pageCount: Int) {}
        fun onOpenFailed(error: Throwable) {}
        fun onPageChanged(page: Int, count: Int) {}
        fun onSelectionChanged(text: String?) {}
        fun onMarksChanged() {}
        fun onTextLoading(loading: Boolean) {}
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
        set(v) { field = v; invalidate() }

    // ---------- document (renderer lives on the worker thread)
    private val worker = HandlerThread("pdf-render").apply { start() }
    private val workHandler = Handler(worker.looper)
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var docGen = 0

    var pageCount = 0
        private set
    private var pw = FloatArray(0)   // page size in points (UI copy)
    private var ph = FloatArray(0)
    private var known = BooleanArray(0)
    private var tops = FloatArray(0) // layout at zoom 1, px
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
    private val queue = ArrayList<Int>()        // pages the worker should draw, nearest first (guarded by itself)
    @Volatile private var queueWidth = 0
    @Volatile private var rendering = -1
    private val pumpPosted = AtomicBoolean(false)
    private var measureNext = 1                  // next page whose size is still a guess (worker)

    // sharp picture of the screen when zoomed in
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
    }
    private val undoStack = ArrayList<Op>()
    private val redoStack = ArrayList<Op>()
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val hasChanges get() = marks.isNotEmpty()

    var tool = PdfTool.NONE
        set(v) { field = v; clearSelection(); invalidate() }
    var penColor = Color.BLACK
    var highlightColor = 0xFFFFD43B.toInt()
    var penWidth = 0.004f       // of page width
    var highlightWidth = 0.022f

    private var drawPage = -1
    private val drawPts = ArrayList<Float>()
    private var drawing = false
    private var multi = false
    private var lastFx = 0f
    private var lastFy = 0f
    private val erased = ArrayList<PdfMark>()

    // ---------- selection
    private class Sel(val page: Int, val chars: List<PdfChar>, var a: Int, var b: Int)
    private var sel: Sel? = null
    private var dragHandle = 0 // 1 start, 2 end
    private val textCache = HashMap<Int, List<PdfChar>>()
    private val textExec = Executors.newSingleThreadExecutor()

    // ---------- fast-scroll thumb
    private var lastMove = 0L
    private var thumbDrag = false
    private var thumbGrab = 0f

    // ---------- paints
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val pagePaint = Paint().apply { color = Color.WHITE }
    private val edgePaint = Paint().apply { color = 0x22000000; style = Paint.Style.STROKE; strokeWidth = 1f }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selPaint = Paint().apply { color = 0x553D7CFF }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3D7CFF.toInt() }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC555555.toInt() }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC222222.toInt() }
    private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 13 * dp; textAlign = Paint.Align.CENTER
    }
    private val tmpRect = RectF()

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
        known = BooleanArray(n).also { if (n > 0) it[0] = true }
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

    private fun relayout(keepAnchor: Boolean) {
        if (width == 0 || pageCount == 0) return
        // remember what is at the top of the screen
        val anchorPage = if (keepAnchor && laidOut) pageAtY((sy) / zoom) else -1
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

    /** Page index at a layout y (zoom 1). */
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

    /** Screen rectangle of page [i]. */
    private fun pageRect(i: Int, out: RectF) {
        val l = margin * zoom - sx
        val t = tops[i] * zoom - sy
        out.set(l, t, l + fitW * zoom, t + heights[i] * zoom)
    }

    /** Screen point → page index and page coordinates (relative to page width). Returns -1 if not on a page. */
    private fun toPage(x: Float, y: Float, out: FloatArray, allowOutside: Boolean = false): Int {
        if (pageCount == 0) return -1
        val ly = (y + sy) / zoom
        var p = pageAtY(ly)
        if (!allowOutside && (ly < tops[p] || ly > tops[p] + heights[p])) {
            // in the gap: the nearest page
            if (p + 1 < pageCount && ly > tops[p] + heights[p] + gap / 2) p += 1
        }
        val lx = (x + sx) / zoom
        out[0] = (lx - margin) / fitW
        out[1] = (ly - tops[p]) / fitW
        if (!allowOutside && (out[0] < 0f || out[0] > 1f)) return -1
        return p
    }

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
        // sharp layer when zoomed in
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
        // marks
        for (i in first..last) drawMarks(canvas, i)
        drawSelection(canvas)
        // prefetch neighbours
        if (last + 1 < pageCount && cache.get(last + 1) == null) want.add(last + 1)
        if (first - 1 >= 0 && cache.get(first - 1) == null) want.add(first - 1)
        request(want, bw)
        drawThumb(canvas)
    }

    private fun drawMarks(canvas: Canvas, i: Int) {
        val r = tmpRect
        pageRect(i, r)
        val s = fitW * zoom
        canvas.save()
        canvas.clipRect(r)
        canvas.translate(r.left, r.top)
        canvas.scale(s, s)
        for (m in marks) if (m.page == i) drawMark(canvas, m)
        if (drawing && drawPage == i && drawPts.size >= 2 && tool != PdfTool.ERASER) {
            val isHl = tool == PdfTool.HIGHLIGHTER
            inkPaint.color = if (isHl) withAlpha(highlightColor, 0x70) else penColor
            inkPaint.strokeWidth = if (isHl) highlightWidth else penWidth
            canvas.drawPath(buildPath(drawPts.toFloatArray()), inkPaint)
        }
        canvas.restore()
    }

    private fun drawMark(canvas: Canvas, m: PdfMark) {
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
        inkPaint.color = if (m.kind == PdfMark.HIGHLIGHTER) withAlpha(m.color, 0x70) else m.color
        inkPaint.strokeWidth = m.width
        canvas.drawPath(path, inkPaint)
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
        val k = fitW * zoom
        for (i in s.a..s.b) {
            val c = s.chars[i]
            if (!c.real) continue
            canvas.drawRect(r.left + c.l * k, r.top + c.t * k, r.left + c.r * k, r.top + c.b * k, selPaint)
        }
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

    private fun drawThumb(canvas: Canvas) {
        if (pageCount == 0 || !thumbVisible()) return
        val label = "${currentPage + 1} / $pageCount"
        val tw = labelText.measureText(label) + 20 * dp
        val cy = height - 34 * dp
        canvas.drawRoundRect(width / 2f - tw / 2, cy - 14 * dp, width / 2f + tw / 2, cy + 14 * dp, 14 * dp, 14 * dp, labelBg)
        canvas.drawText(label, width / 2f, cy + 4.5f * dp, labelText)
        if (pageCount > 3 && maxSy > height * 2) {
            val t = thumbTop()
            canvas.drawRoundRect(width - 9 * dp, t, width - 3 * dp, t + thumbH, 3 * dp, 3 * dp, thumbPaint)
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
        // 1. pages on screen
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
        // 2. sharp picture of the zoomed screen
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
        // 3. real sizes of pages not opened yet (a few at a time)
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
                    if (w > 0 && i < pageCount) {
                        known[i] = true
                        if (w != pw[i] || h != ph[i]) { pw[i] = w; ph[i] = h; changed = true }
                    }
                }
                if (changed) relayout(keepAnchor = true)
            }
            kick()
        }
    }

    private fun setSize(p: Int, w: Float, h: Float) {
        if (p >= pageCount) return
        known[p] = true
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
            c.drawRect(clip, pagePaint)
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
            scrollByPx(dx, dy)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (scaledThisGesture) return false
            scroller.fling(sx.toInt(), sy.toInt(), -vx.toInt(), -vy.toInt(), 0, maxSx.toInt(), 0, maxSy.toInt())
            postInvalidateOnAnimation()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val target = if (zoom < 1.6f) 2.5f else 1f
            animateZoom(target, e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (tool == PdfTool.NONE && !scaledThisGesture) startSelection(e.x, e.y)
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (sel != null) clearSelection() else listener?.onTap()
            return true
        }
    })

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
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
        if (e.actionMasked == MotionEvent.ACTION_DOWN) scaledThisGesture = false
        if (thumbTouch(e)) return true
        if (handleTouch(e)) return true
        scaler.onTouchEvent(e)
        if (tool != PdfTool.NONE) {
            drawTouch(e)
            return true
        }
        gestures.onTouchEvent(e)
        return true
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

    // ---------- selection handles
    private fun handleTouch(e: MotionEvent): Boolean {
        val s = sel ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = RectF()
                pageRect(s.page, r)
                val k = fitW * zoom
                val rad = 9 * dp
                val ca = s.chars[s.a]; val cb = s.chars[s.b]
                val ax = r.left + ca.l * k; val ay = r.top + ca.b * k + rad
                val bx = r.left + cb.r * k; val by = r.top + cb.b * k + rad
                val da = hypot(e.x - ax, e.y - ay)
                val db = hypot(e.x - bx, e.y - by)
                val reach = 30 * dp
                dragHandle = when {
                    db < reach && db <= da -> 2
                    da < reach -> 1
                    else -> 0
                }
                return dragHandle != 0
            }
            MotionEvent.ACTION_MOVE -> if (dragHandle != 0) {
                val pt = FloatArray(2)
                val r = RectF()
                pageRect(s.page, r)
                val k = fitW * zoom
                pt[0] = (e.x - r.left) / k
                pt[1] = (e.y - 18 * dp - r.top) / k
                val i = nearestChar(s.chars, pt[0], pt[1], Float.MAX_VALUE)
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

    private fun startSelection(x: Float, y: Float) {
        val pt = FloatArray(2)
        val p = toPage(x, y, pt)
        if (p < 0) return
        withText(p) { chars ->
            val i = nearestChar(chars, pt[0], pt[1], 0.04f)
            if (i < 0) { listener?.onSelectionChanged(null); return@withText }
            var a = i
            var b = i
            if (chars[i].c.isLetterOrDigit()) {
                while (a > 0 && chars[a - 1].real && chars[a - 1].c.isLetterOrDigit()) a--
                while (b < chars.size - 1 && chars[b + 1].real && chars[b + 1].c.isLetterOrDigit()) b++
            }
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            sel = Sel(p, chars, a, b)
            invalidate()
            listener?.onSelectionChanged(selectedText())
        }
    }

    private fun nearestChar(chars: List<PdfChar>, u: Float, v: Float, limit: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in chars.indices) {
            val c = chars[i]
            if (!c.real) continue
            val dx = if (u < c.l) c.l - u else if (u > c.r) u - c.r else 0f
            val dy = if (v < c.t) c.t - v else if (v > c.b) v - c.b else 0f
            val d = dx + dy * 2.5f // prefer the same line
            if (d < bestD) { bestD = d; best = i }
        }
        return if (bestD <= limit) best else -1
    }

    private fun withText(p: Int, then: (List<PdfChar>) -> Unit) {
        textCache[p]?.let { then(it); return }
        val src = textSource ?: return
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

    fun selectedText(): String? {
        val s = sel ?: return null
        val sb = StringBuilder()
        for (i in s.a..s.b) sb.append(s.chars[i].c)
        return sb.toString().trim()
    }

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

    /** Turns the selected text into a highlight mark. */
    fun highlightSelection(color: Int) {
        val s = sel ?: return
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
        if (rects.isNotEmpty()) add(PdfMark(s.page, PdfMark.RECTS, color, 0f, rects.toFloatArray()))
        clearSelection()
    }

    // ---------- drawing marks
    private fun drawTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multi = false
                scroller.forceFinished(true)
                val pt = FloatArray(2)
                val p = toPage(e.x, e.y, pt, allowOutside = true)
                drawPage = p
                drawPts.clear()
                erased.clear()
                drawing = p >= 0
                if (drawing) {
                    if (tool == PdfTool.ERASER) eraseAt(p, pt[0], pt[1])
                    else { drawPts.add(pt[0]); drawPts.add(pt[1]) }
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // two fingers: move / zoom the page instead of drawing
                if (drawing && tool != PdfTool.ERASER) drawPts.clear()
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
                    for (h in 0 until e.historySize) {
                        addDrawPoint(e.getHistoricalX(h), e.getHistoricalY(h), pt)
                    }
                    addDrawPoint(e.x, e.y, pt)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (drawing) {
                    if (tool == PdfTool.ERASER) {
                        if (erased.isNotEmpty()) push(Op.Remove(ArrayList(erased)))
                        erased.clear()
                    } else if (drawPts.size >= 2) {
                        val hl = tool == PdfTool.HIGHLIGHTER
                        add(
                            PdfMark(
                                drawPage, if (hl) PdfMark.HIGHLIGHTER else PdfMark.PEN,
                                if (hl) highlightColor else penColor,
                                if (hl) highlightWidth else penWidth,
                                drawPts.toFloatArray(),
                            ),
                        )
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

    private fun addDrawPoint(x: Float, y: Float, pt: FloatArray) {
        val k = fitW * zoom
        val r = RectF()
        pageRect(drawPage, r)
        pt[0] = (x - r.left) / k
        pt[1] = (y - r.top) / k
        if (tool == PdfTool.ERASER) { eraseAt(drawPage, pt[0], pt[1]); return }
        val n = drawPts.size
        if (n >= 2) {
            val dx = (pt[0] - drawPts[n - 2]) * k
            val dy = (pt[1] - drawPts[n - 1]) * k
            if (dx * dx + dy * dy < 2.5f * dp * 2.5f * dp) return
        }
        drawPts.add(pt[0]); drawPts.add(pt[1])
    }

    private fun eraseAt(page: Int, u: Float, v: Float) {
        val rad = 14 * dp / (fitW * zoom)
        val hit = marks.filter { m -> m.page == page && hits(m, u, v, rad) }
        if (hit.isEmpty()) return
        marks.removeAll(hit.toSet())
        erased.addAll(hit)
        invalidate()
        listener?.onMarksChanged()
    }

    private fun hits(m: PdfMark, u: Float, v: Float, rad: Float): Boolean {
        val p = m.pts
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
            if (k + 3 < p.size) {
                // segment distance for fast strokes
                val ax = p[k]; val ay = p[k + 1]; val bx = p[k + 2]; val by = p[k + 3]
                val vx = bx - ax; val vy = by - ay
                val len = vx * vx + vy * vy
                if (len > 0f) {
                    val t = (((u - ax) * vx + (v - ay) * vy) / len).coerceIn(0f, 1f)
                    if (hypot(ax + t * vx - u, ay + t * vy - v) < reach) return true
                }
            }
            k += 2
        }
        return false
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
            is Op.Add -> marks.remove(op.m)
            is Op.Remove -> marks.addAll(op.list)
        }
        redoStack.add(op)
        invalidate()
        listener?.onMarksChanged()
    }

    fun redo() {
        val op = redoStack.removeLastOrNull() ?: return
        when (op) {
            is Op.Add -> marks.add(op.m)
            is Op.Remove -> marks.removeAll(op.list.toSet())
        }
        undoStack.add(op)
        invalidate()
        listener?.onMarksChanged()
    }
}
