package com.eazaz.smartnotes.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import androidx.core.content.FileProvider
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.data.ImageStore
import com.eazaz.smartnotes.data.Note
import com.eazaz.smartnotes.ui.theme.NoteColors
import java.io.File
import java.io.FileOutputStream

/** Shares a note as a picture, a PDF or plain text, keeping its color and layout. */
object NoteSharer {


    fun shareText(context: Context, note: Note) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            if (note.title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, note.title)
            putExtra(Intent.EXTRA_TEXT, plainText(note))
        }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share)))
    }

    fun shareImage(context: Context, note: Note, store: ImageStore) {
        val width = 1080
        val pad = 72f
        val gap = 28f
        val contentW = (width - 2 * pad).toInt()
        val pics = loadPictures(store, note, contentW, 4000)
        val hasText = hasText(note)
        val layout = buildLayout(note, contentW, 44f)
        val picsH = pics.sumOf { it.height } + gap * pics.size
        val textH = if (hasText) layout.height.toFloat() else 0f
        val height = (pad + picsH + textH + pad).toInt().coerceIn(200, 16000)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        drawCard(canvas, RectF(0f, 0f, width.toFloat(), height.toFloat()), note, 0f)
        var y = pad
        pics.forEach { canvas.drawBitmap(it, pad, y, null); y += it.height + gap; it.recycle() }
        if (hasText) {
            canvas.save()
            canvas.translate(pad, y)
            layout.draw(canvas)
            canvas.restore()
        }
        val file = outFile(context, note, "png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        sendFile(context, file, "image/png", note)
    }

    fun sharePdf(context: Context, note: Note, store: ImageStore) {
        val pageW = 595 // A4 in points
        val pageH = 842
        val margin = 40f
        val inner = 24f
        val gap = 14f
        val textW = (pageW - 2 * margin - 2 * inner).toInt()
        val topY = margin + inner
        val bottomY = pageH - margin - inner
        val layout = buildLayout(note, textW, 12f)
        val pics = loadPictures(store, note, textW, (bottomY - topY).toInt())

        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        fun newPage(): Canvas {
            page?.let { doc.finishPage(it) }
            pageNo++
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            page = pg
            pg.canvas.drawColor(Color.WHITE)
            drawCard(pg.canvas, RectF(margin, margin, pageW - margin, pageH - margin), note, 14f)
            return pg.canvas
        }
        var c = newPage()
        var y = topY

        pics.forEach { pic ->
            if (y + pic.height > bottomY && y > topY) { c = newPage(); y = topY }
            c.drawBitmap(pic, margin + inner, y, null)
            y += pic.height + gap
            pic.recycle()
        }

        if (hasText(note)) {
            var startLine = 0
            while (startLine < layout.lineCount) {
                val avail = bottomY - y
                val top = layout.getLineTop(startLine)
                var end = startLine
                while (end < layout.lineCount && (layout.getLineBottom(end) - top).toFloat() <= avail) end++
                if (end == startLine) {
                    if (y > topY) { c = newPage(); y = topY; continue }
                    end = startLine + 1
                }
                val usedH = layout.getLineBottom(end - 1) - top
                c.save()
                c.clipRect(margin + inner, y, pageW - margin - inner, y + usedH)
                c.translate(margin + inner, y - top)
                layout.draw(c)
                c.restore()
                y += usedH
                startLine = end
                if (startLine < layout.lineCount) { c = newPage(); y = topY }
            }
        }
        page?.let { doc.finishPage(it) }

        val file = outFile(context, note, "pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        sendFile(context, file, "application/pdf", note)
    }

    private fun hasText(note: Note) = note.title.isNotBlank() || note.content.isNotBlank() ||
        note.items.any { it.text.isNotBlank() } || note.labels.isNotEmpty()

    /** The note's pictures scaled to [maxW] wide (and at most [maxH] tall). */
    private fun loadPictures(store: ImageStore, note: Note, maxW: Int, maxH: Int): List<Bitmap> =
        note.images.mapNotNull { img ->
            val f = store.file(img.file)
            if (!f.exists()) return@mapNotNull null
            val raw = BitmapFactory.decodeFile(f.path) ?: return@mapNotNull null
            val scale = minOf(maxW.toFloat() / raw.width, maxH.toFloat() / raw.height)
            val w = (raw.width * scale).toInt().coerceAtLeast(1)
            val h = (raw.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(raw, w, h, true).also { if (it != raw) raw.recycle() }
        }

    // ------------------------------------------------------------------ helpers

    private fun drawCard(canvas: Canvas, rect: RectF, note: Note, radius: Float) {
        val bg = NoteColors.shareArgb(note.color)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
        canvas.drawRoundRect(rect, radius, radius, fill)
        if (note.color !in 1 until NoteColors.count && radius > 0f) {
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1f; color = 0xFFDADCE0.toInt()
            }
            canvas.drawRoundRect(rect, radius, radius, border)
        }
    }

    private fun buildLayout(note: Note, width: Int, textSize: Float): StaticLayout {
        val INK = NoteColors.shareTextArgb(note.color)
        val MUTED = NoteColors.shareMutedArgb(note.color)
        val sb = SpannableStringBuilder()
        if (note.title.isNotBlank()) {
            val s = sb.length
            sb.append(note.title.trim())
            sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(TypefaceSpan("sans-serif"), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(1.3f), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.append("\n\n")
        }
        if (note.isChecklist) {
            val ordered = note.items.filter { !it.checked } + note.items.filter { it.checked }
            ordered.filter { it.text.isNotBlank() }.forEachIndexed { i, item ->
                if (i > 0) sb.append("\n")
                val s = sb.length
                sb.append(if (item.checked) "☑  " else "☐  ")
                sb.append(item.text)
                if (item.checked) {
                    sb.setSpan(StrikethroughSpan(), s + 3, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(MUTED), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        } else {
            sb.append(note.content.trimEnd())
        }
        if (note.labels.isNotEmpty()) {
            sb.append("\n\n")
            val s = sb.length
            sb.append(note.labels.joinToString("    ") { "# $it" })
            sb.setSpan(ForegroundColorSpan(MUTED), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(0.8f), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (sb.isEmpty()) sb.append(" ")

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            this.textSize = textSize
            typeface = Typeface.MONOSPACE
        }
        return StaticLayout.Builder.obtain(sb, 0, sb.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.2f)
            .setIncludePad(true)
            .build()
    }

    private fun plainText(note: Note): String = buildString {
        if (note.title.isNotBlank()) append(note.title.trim()).append("\n\n")
        if (note.isChecklist) {
            val ordered = note.items.filter { !it.checked } + note.items.filter { it.checked }
            append(ordered.filter { it.text.isNotBlank() }
                .joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text })
        } else {
            append(note.content.trimEnd())
        }
    }

    private fun outFile(context: Context, note: Note, ext: String): File {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // keep the cache small
        val base = note.title.trim().take(40).replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").ifBlank { "note" }
        return File(dir, "$base.$ext")
    }

    private fun sendFile(context: Context, file: File, mime: String, note: Note) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            if (note.title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, note.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share)))
    }
}
