package com.eazaz.smartnotes.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlin.math.max

/**
 * Reads page text (with the position of every letter) and writes marks into the PDF.
 * Works on a private copy of the file; all calls are blocking, run them off the main thread.
 */
class PdfFile(context: Context, private val uri: Uri) {
    private val app = context.applicationContext
    private val copy = File(app.cacheDir, "pdf_src.pdf")
    private var copied = false
    private var doc: PDDocument? = null
    private val text = HashMap<Int, List<PdfChar>>()

    @Synchronized
    private fun source(): File {
        if (!copied) {
            app.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
            copied = true
        }
        return copy
    }

    @Synchronized
    private fun document(): PDDocument {
        doc?.let { return it }
        PDFBoxResourceLoader.init(app)
        val d = PDDocument.load(source(), MemoryUsageSetting.setupTempFileOnly())
        doc = d
        return d
    }

    /** Letters of page [index] (0-based) with their boxes. */
    @Synchronized
    fun pageText(index: Int): List<PdfChar> {
        text[index]?.let { return it }
        val d = document()
        if (index !in 0 until d.numberOfPages) return emptyList()
        val page = d.getPage(index)
        val crop = page.cropBox
        val rot = ((page.rotation % 360) + 360) % 360
        val dispW = if (rot % 180 == 0) crop.width else crop.height
        val stripper = CharStripper(max(1f, dispW))
        stripper.setSortByPosition(true)
        stripper.setStartPage(index + 1)
        stripper.setEndPage(index + 1)
        runCatching { stripper.getText(d) }
        val out: List<PdfChar> = stripper.out
        text[index] = out
        return out
    }

    @Synchronized
    fun close() {
        runCatching { doc?.close() }
        doc = null
        text.clear()
        copied = false
        copy.delete()
    }

    /** Writes [marks] into a new file [out]. */
    @Synchronized
    fun writeMarks(marks: List<PdfMark>, out: File) {
        PDFBoxResourceLoader.init(app)
        PDDocument.load(source(), MemoryUsageSetting.setupTempFileOnly()).use { d ->
            for ((index, list) in marks.groupBy { it.page }) {
                if (index !in 0 until d.numberOfPages) continue
                val page = d.getPage(index)
                val crop = page.cropBox
                val w = crop.width
                val h = crop.height
                val llx = crop.lowerLeftX
                val lly = crop.lowerLeftY
                val rot = ((page.rotation % 360) + 360) % 360
                val dispW = if (rot % 180 == 0) w else h
                val p = FloatArray(2)
                // page-width units (top-left origin, as shown) → PDF points (bottom-left origin)
                fun map(u: Float, v: Float) {
                    val dx = u * dispW
                    val dy = v * dispW
                    when (rot) {
                        90 -> { p[0] = dy; p[1] = dx }
                        180 -> { p[0] = w - dx; p[1] = dy }
                        270 -> { p[0] = w - dy; p[1] = h - dx }
                        else -> { p[0] = dx; p[1] = h - dy }
                    }
                    p[0] += llx
                    p[1] += lly
                }
                PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for (m in list) {
                        val r = ((m.color shr 16) and 0xFF) / 255f
                        val g = ((m.color shr 8) and 0xFF) / 255f
                        val b = (m.color and 0xFF) / 255f
                        cs.saveGraphicsState()
                        if (m.kind != PdfMark.PEN) {
                            val gs = PDExtendedGraphicsState()
                            gs.setStrokingAlphaConstant(0.44f)
                            gs.setNonStrokingAlphaConstant(0.4f)
                            cs.setGraphicsStateParameters(gs)
                        }
                        if (m.kind == PdfMark.RECTS) {
                            cs.setNonStrokingColor(r, g, b)
                            var k = 0
                            while (k + 3 < m.pts.size) {
                                val l = m.pts[k]; val t = m.pts[k + 1]; val rr = m.pts[k + 2]; val bb = m.pts[k + 3]
                                map(l, t); cs.moveTo(p[0], p[1])
                                map(rr, t); cs.lineTo(p[0], p[1])
                                map(rr, bb); cs.lineTo(p[0], p[1])
                                map(l, bb); cs.lineTo(p[0], p[1])
                                cs.closePath()
                                k += 4
                            }
                            cs.fill()
                        } else {
                            cs.setStrokingColor(r, g, b)
                            cs.setLineWidth(max(0.3f, m.width * dispW))
                            cs.setLineCapStyle(1)
                            cs.setLineJoinStyle(1)
                            val pts = m.pts
                            map(pts[0], pts[1]); cs.moveTo(p[0], p[1])
                            if (pts.size == 2) { cs.lineTo(p[0] + 0.01f, p[1]) }
                            var k = 2
                            while (k + 1 < pts.size) {
                                map(pts[k], pts[k + 1]); cs.lineTo(p[0], p[1])
                                k += 2
                            }
                            cs.stroke()
                        }
                        cs.restoreGraphicsState()
                    }
                }
            }
            d.save(out)
        }
    }
}

/** Collects every letter with its box, relative to the page width. */
private class CharStripper(private val dispW: Float) : PDFTextStripper() {
    val out = ArrayList<PdfChar>()

    override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
        val list = textPositions ?: return
        for (tp in list) {
            val s = tp.unicode ?: continue
            if (s.isEmpty()) continue
            var hh = tp.height
            if (hh < 0.5f) hh = tp.fontSizeInPt * 0.7f
            if (hh < 0.5f) hh = 8f
            val x = tp.x
            val y = tp.y
            val w = max(0.5f, tp.width)
            val top = (y - hh * 1.2f) / dispW
            val bottom = (y + hh * 0.3f) / dispW
            val step = w / s.length
            for ((k, ch) in s.withIndex()) {
                out.add(PdfChar(ch, (x + step * k) / dispW, top, (x + step * (k + 1)) / dispW, bottom, ch != ' '))
            }
        }
    }

    override fun writeWordSeparator() = virtual(' ')

    override fun writeLineSeparator() = virtual('\n')

    private fun virtual(c: Char) {
        val last = out.lastOrNull() ?: return
        if (!last.real) return
        out.add(PdfChar(c, last.r, last.t, last.r, last.b, false))
    }
}
