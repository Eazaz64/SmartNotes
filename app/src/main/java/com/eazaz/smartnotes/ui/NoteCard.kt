package com.eazaz.smartnotes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.data.ImageStore
import com.eazaz.smartnotes.data.Note
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.NoteColors
import com.eazaz.smartnotes.ui.theme.NoteFont

/** "total = 120 + 750 = 870" → ("total", "870"): shown at the bottom of a card. */
fun noteFooter(note: Note): Pair<String, String>? {
    val lines = if (note.isChecklist) note.items.map { it.text } else note.content.split("\n")
    for (line in lines.asReversed()) {
        val eq = line.indexOf('=')
        if (eq <= 0) continue
        val label = line.substring(0, eq).trim()
        if (label.isEmpty() || label.any { it.isDigit() } || !label.any { it.isLetter() }) continue
        val num = Regex("-?[0-9০-৯][0-9০-৯.,]*\\s*$").find(line.trimEnd())?.value?.trim() ?: continue
        if (line.lastIndexOf('=') == eq && line.substring(eq + 1).trim() != num) continue
        return label to num
    }
    return null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteCard(note: Note, store: ImageStore, onClick: () -> Unit) {
    val ez = Ez.colors
    val fg = NoteColors.contentOf(note.color)
    val muted = NoteColors.mutedOf(note.color)
    val plain = note.color !in 1 until NoteColors.count
    val footer = noteFooter(note)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = NoteColors.of(note.color),
        contentColor = fg,
        border = if (plain) BorderStroke(1.dp, ez.line) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
      Column {
        if (note.images.isNotEmpty()) {
            NoteImagesGrid(note.images, store, corner = 0.dp, maxSide = 600, limit = 3, gap = 2.dp)
        }
        val hasText = note.title.isNotBlank() || note.pinned || note.content.isNotBlank() ||
            note.items.any { it.text.isNotBlank() } || note.labels.isNotEmpty()
        if (hasText) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (note.title.isNotBlank() || note.pinned) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        note.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (note.pinned) {
                        Icon(Icons.Filled.PushPin, null, tint = fg, modifier = Modifier.size(15.dp))
                    }
                }
            }
            if (note.isChecklist) {
                val ordered = note.items.filter { !it.checked } + note.items.filter { it.checked }
                val shown = ordered.filter { it.text.isNotBlank() }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.take(8).forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .then(
                                        if (item.checked) Modifier.background(fg, RoundedCornerShape(4.dp))
                                        else Modifier.border(1.5.dp, fg, RoundedCornerShape(4.dp)),
                                    ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                item.text,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (item.checked) muted else fg,
                                textDecoration = if (item.checked) TextDecoration.LineThrough else null,
                            )
                        }
                    }
                }
                if (shown.size > 8) {
                    Text(stringResource(R.string.more_items, shown.size - 8), fontSize = 12.sp, color = muted)
                }
            } else if (note.content.isNotBlank()) {
                Text(
                    note.content.trim(),
                    fontFamily = NoteFont,
                    fontSize = 12.5.sp,
                    lineHeight = 21.sp,
                    maxLines = 9,
                    overflow = TextOverflow.Ellipsis,
                    color = if (note.color == NoteColors.INK && !ez.dark) Color(0xFFCFCFC8) else fg,
                )
            }
            if (footer != null) {
                HorizontalDivider(color = if (note.color == NoteColors.INK) Color(0xFF3A3A38) else fg.copy(alpha = 0.12f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(footer.first, fontSize = 12.sp, color = muted, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(
                        footer.second,
                        fontFamily = NoteFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (note.color == NoteColors.INK) 19.sp else 15.sp,
                        color = if (note.color == NoteColors.INK) ez.yellow else fg,
                    )
                }
            }
            if (note.labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    note.labels.forEach { LabelChip(it, onColor = fg) }
                }
            }
        }
      }
    }
}

@Composable
fun LabelChip(text: String, onColor: Color = Ez.colors.ink, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(50)
    val bg = onColor.copy(alpha = 0.09f)
    val content: @Composable () -> Unit = {
        Text(
            text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = onColor,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
    if (onClick != null) Surface(onClick = onClick, shape = shape, color = bg, content = content)
    else Surface(shape = shape, color = bg, content = content)
}
