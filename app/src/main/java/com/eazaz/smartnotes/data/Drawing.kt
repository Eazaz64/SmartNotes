package com.eazaz.smartnotes.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class DrawTool { PEN, MARKER, HIGHLIGHTER, ERASER, LINE, RECT, OVAL, ARROW, TEXT, SELECT;
    val isShape get() = this == LINE || this == RECT || this == OVAL || this == ARROW
}

/**
 * One pen stroke, shape or text box. Points are x,y pairs in the drawing's own coordinates.
 * For TEXT: points = top-left corner, width = font size, [text] the words, [bold] the style.
 */
data class DrawStroke(
    val tool: DrawTool,
    val color: Int,
    val width: Float,
    val points: FloatArray,
    val text: String? = null,
    val bold: Boolean = false,
) {
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)

    /** Moved by (dx, dy). */
    fun moved(dx: Float, dy: Float) = copy(points = FloatArray(points.size) { i -> points[i] + if (i % 2 == 0) dx else dy })

    /** Scaled by [k] around (ox, oy). Text gets bigger; pen lines keep their thickness. */
    fun scaled(k: Float, ox: Float, oy: Float) = copy(
        points = FloatArray(points.size) { i -> if (i % 2 == 0) ox + (points[i] - ox) * k else oy + (points[i] - oy) * k },
        width = if (tool == DrawTool.TEXT) width * k else width,
    )
}

/** [background] = the photo being marked up (file name), or null for a drawing on white paper. */
data class Drawing(
    val width: Int,
    val height: Int,
    val grid: Boolean,
    val strokes: List<DrawStroke>,
    val background: String? = null,
) {

    fun toJson(): String = JSONObject().apply {
        put("w", width); put("h", height); put("grid", grid)
        if (background != null) put("bg", background)
        put("strokes", JSONArray().apply {
            strokes.forEach { s ->
                put(JSONObject().apply {
                    put("t", s.tool.name); put("c", s.color); put("w", s.width.toDouble())
                    if (s.text != null) put("x", s.text)
                    if (s.bold) put("b", true)
                    put("p", JSONArray().apply { s.points.forEach { put(Math.round(it * 10) / 10.0) } })
                })
            }
        })
    }.toString()

    companion object {
        fun fromJson(text: String): Drawing {
            val o = JSONObject(text)
            val arr = o.getJSONArray("strokes")
            return Drawing(
                o.getInt("w"), o.getInt("h"), o.optBoolean("grid"),
                (0 until arr.length()).map { i ->
                    val s = arr.getJSONObject(i)
                    val p = s.getJSONArray("p")
                    DrawStroke(
                        runCatching { DrawTool.valueOf(s.getString("t")) }.getOrDefault(DrawTool.PEN),
                        s.getInt("c"), s.getDouble("w").toFloat(),
                        FloatArray(p.length()) { p.getDouble(it).toFloat() },
                        if (s.has("x")) s.getString("x") else null,
                        s.optBoolean("b"),
                    )
                },
                if (o.has("bg")) o.getString("bg") else null,
            )
        }
    }
}

/** Draws strokes with Android's canvas: used both on screen and when saving the picture. */
object DrawingRenderer {
    const val PAPER = Color.WHITE
    private const val GRID = 0xFFE4E2DA.toInt()
    const val GRID_STEP = 48f

    fun paintFor(s: DrawStroke) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = s.color
        strokeWidth = s.width
        if (s.tool == DrawTool.HIGHLIGHTER) {
            alpha = 90
            strokeCap = Paint.Cap.SQUARE
        }
    }

    fun drawGrid(c: Canvas, w: Float, h: Float, step: Float) {
        val p = Paint().apply { color = GRID; strokeWidth = 1.5f }
        var x = step
        while (x < w) { c.drawLine(x, 0f, x, h, p); x += step }
        var y = step
        while (y < h) { c.drawLine(0f, y, w, y, p); y += step }
    }

    fun textPaint(s: DrawStroke) = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = s.color
        textSize = s.width
        typeface = if (s.bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
    }

    /** The box a stroke, shape or text covers. */
    fun bounds(s: DrawStroke): RectF {
        val p = s.points
        if (s.tool == DrawTool.TEXT && p.size >= 2) {
            val paint = textPaint(s)
            val lines = (s.text ?: "").split("\n")
            val w = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
            val h = lines.size * s.width * 1.25f
            return RectF(p[0], p[1], p[0] + max(w, s.width), p[1] + h)
        }
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var i = 0
        while (i + 1 < p.size) {
            l = min(l, p[i]); r = max(r, p[i]); t = min(t, p[i + 1]); b = max(b, p[i + 1]); i += 2
        }
        val pad = s.width / 2 + if (s.tool == DrawTool.ARROW) 14f + s.width * 3 else 0f
        return RectF(l - pad, t - pad, r + pad, b + pad)
    }

    /** Index of the item at (x, y) for the Select tool (top-most, smallest first), or -1. */
    fun pick(strokes: List<DrawStroke>, x: Float, y: Float, r: Float): Int {
        var best = -1
        var bestArea = Float.MAX_VALUE
        for (i in strokes.indices.reversed()) {
            val s = strokes[i]
            val bx = bounds(s)
            val inside = x in bx.left - r..bx.right + r && y in bx.top - r..bx.bottom + r
            val hit = when (s.tool) {
                DrawTool.TEXT, DrawTool.RECT, DrawTool.OVAL -> inside
                else -> hits(s, x, y, r)
            }
            if (hit) {
                val area = bx.width() * bx.height()
                if (best == -1 || area < bestArea * 0.5f) { best = i; bestArea = area }
            }
        }
        return best
    }

    fun drawStroke(c: Canvas, s: DrawStroke) {
        val pts = s.points
        if (pts.size < 2) return
        if (s.tool == DrawTool.TEXT) {
            val paint = textPaint(s)
            val fm = paint.fontMetrics
            (s.text ?: "").split("\n").forEachIndexed { i, line ->
                c.drawText(line, pts[0], pts[1] + i * s.width * 1.25f - fm.ascent, paint)
            }
            return
        }
        val paint = paintFor(s)
        if (s.tool.isShape && pts.size >= 4) {
            val x1 = pts[0]; val y1 = pts[1]; val x2 = pts[pts.size - 2]; val y2 = pts[pts.size - 1]
            when (s.tool) {
                DrawTool.LINE -> c.drawLine(x1, y1, x2, y2, paint)
                DrawTool.RECT -> c.drawRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2), paint)
                DrawTool.OVAL -> c.drawOval(RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2)), paint)
                DrawTool.ARROW -> {
                    c.drawLine(x1, y1, x2, y2, paint)
                    val a = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                    val len = 14f + s.width * 3
                    for (d in listOf(Math.toRadians(150.0), Math.toRadians(-150.0))) {
                        c.drawLine(x2, y2, x2 + (len * cos(a + d)).toFloat(), y2 + (len * sin(a + d)).toFloat(), paint)
                    }
                }
                else -> {}
            }
            return
        }
        if (pts.size == 2) {
            paint.style = Paint.Style.FILL
            c.drawCircle(pts[0], pts[1], s.width / 2, paint)
            return
        }
        val path = Path()
        path.moveTo(pts[0], pts[1])
        var i = 2
        while (i + 1 < pts.size) {
            val px = pts[i - 2]; val py = pts[i - 1]
            val x = pts[i]; val y = pts[i + 1]
            path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
            i += 2
        }
        path.lineTo(pts[pts.size - 2], pts[pts.size - 1])
        c.drawPath(path, paint)
    }

    fun drawAll(c: Canvas, d: Drawing) {
        d.strokes.forEach { drawStroke(c, it) }
    }

    /** True if the eraser at (x, y) with radius r touches the stroke. */
    fun hits(s: DrawStroke, x: Float, y: Float, r: Float): Boolean {
        val p = s.points
        if (s.tool == DrawTool.TEXT) {
            val bx = bounds(s)
            return x in bx.left - r..bx.right + r && y in bx.top - r..bx.bottom + r
        }
        val reach = r + s.width / 2
        if (s.tool.isShape && p.size >= 4) {
            val x1 = p[0]; val y1 = p[1]; val x2 = p[p.size - 2]; val y2 = p[p.size - 1]
            return when (s.tool) {
                DrawTool.RECT, DrawTool.OVAL -> {
                    val l = min(x1, x2); val t = min(y1, y2); val rr = max(x1, x2); val b = max(y1, y2)
                    val nearEdge = (x in l - reach..rr + reach && y in t - reach..b + reach) &&
                        !(x in l + reach..rr - reach && y in t + reach..b - reach)
                    nearEdge
                }
                else -> segDist(x, y, x1, y1, x2, y2) <= reach
            }
        }
        var i = 0
        while (i + 3 < p.size) {
            if (segDist(x, y, p[i], p[i + 1], p[i + 2], p[i + 3]) <= reach) return true
            i += 2
        }
        return p.size >= 2 && hypot(x - p[0], y - p[1]) <= reach
    }

    private fun segDist(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1; val dy = y2 - y1
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((px - x1) * dx + (py - y1) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    /** Only the marks, on a transparent picture (used to put them on a PDF page). */
    fun overlay(d: Drawing): Bitmap {
        val out = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        drawAll(Canvas(out), d)
        return out
    }

    /** A marked-up photo: the photo with the strokes on top, full size. */
    fun onPhoto(d: Drawing, photo: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(photo, null, RectF(0f, 0f, d.width.toFloat(), d.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        if (d.grid) drawGrid(c, d.width.toFloat(), d.height.toFloat(), GRID_STEP)
        drawAll(c, d)
        return out
    }

    /** The picture saved into the note: white paper, cropped to what was drawn. */
    fun toBitmap(d: Drawing): Bitmap? {
        if (d.strokes.isEmpty()) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        d.strokes.forEach { s ->
            val bx = bounds(s)
            l = min(l, bx.left - 16f); r = max(r, bx.right + 16f)
            t = min(t, bx.top - 16f); b = max(b, bx.bottom + 16f)
        }
        val margin = 40f
        l = max(0f, l - margin); t = max(0f, t - margin)
        r = min(d.width.toFloat(), r + margin); b = min(d.height.toFloat(), b + margin)
        // keep a sensible minimum size
        if (r - l < 320f) { val c = (l + r) / 2; l = max(0f, c - 160f); r = min(d.width.toFloat(), c + 160f) }
        if (b - t < 240f) { val c = (t + b) / 2; t = max(0f, c - 120f); b = min(d.height.toFloat(), c + 120f) }
        val w = (r - l).toInt().coerceAtLeast(1)
        val h = (b - t).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(PAPER)
        c.translate(-l, -t)
        if (d.grid) drawGrid(c, d.width.toFloat(), d.height.toFloat(), GRID_STEP)
        drawAll(c, d)
        return bmp
    }
}
