package com.eazaz.smartnotes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.data.ImageStore
import com.eazaz.smartnotes.data.NoteImage
import com.eazaz.smartnotes.ui.theme.Ez

/** Loads a picture in the background; null while loading. */
@Composable
fun rememberNoteBitmap(store: ImageStore, name: String, maxSide: Int): ImageBitmap? {
    val state by produceState<ImageBitmap?>(null, name, maxSide) {
        value = store.load(name, maxSide)?.asImageBitmap()
    }
    return state
}

@Composable
private fun NoteImageTile(store: ImageStore, img: NoteImage, modifier: Modifier, maxSide: Int, natural: Boolean, onClick: (() -> Unit)?) {
    val bmp = rememberNoteBitmap(store, img.file, maxSide)
    val ez = Ez.colors
    val ratio = if (natural && bmp != null) (bmp.width.toFloat() / bmp.height).coerceIn(0.6f, 3f) else 1f
    Box(
        modifier
            .aspectRatio(ratio)
            .background(ez.soft)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (bmp != null) {
            Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Pictures at the top of a note: one picture full width, more in rows of two or three.
 * [limit] shows only the first few (for cards).
 */
@Composable
fun NoteImagesGrid(
    images: List<NoteImage>,
    store: ImageStore,
    corner: Dp,
    maxSide: Int,
    limit: Int = Int.MAX_VALUE,
    gap: Dp = 3.dp,
    onClick: ((NoteImage) -> Unit)? = null,
) {
    val shown = images.take(limit)
    if (shown.isEmpty()) return
    Column(
        verticalArrangement = Arrangement.spacedBy(gap),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(corner)),
    ) {
        if (shown.size == 1) {
            NoteImageTile(store, shown[0], Modifier.fillMaxWidth().heightIn(max = 420.dp), maxSide, natural = true, onClick?.let { { it(shown[0]) } })
        } else {
            val perRow = if (shown.size == 3 || shown.size > 4) 3 else 2
            shown.chunked(perRow).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { img ->
                        NoteImageTile(store, img, Modifier.weight(1f), maxSide / perRow, natural = false, onClick?.let { { it(img) } })
                    }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Full-screen pictures: swipe between them, pinch or double-tap to zoom. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewer(
    images: List<NoteImage>,
    start: NoteImage,
    store: ImageStore,
    busy: Boolean,
    onDismiss: () -> Unit,
    onDelete: (NoteImage) -> Unit,
    onGrabText: (NoteImage) -> Unit,
    onMarkup: (NoteImage) -> Unit,
) {
    if (images.isEmpty()) {
        onDismiss()
        return
    }
    val pager = rememberPagerState(initialPage = images.indexOfFirst { it.id == start.id }.coerceAtLeast(0)) { images.size }
    var zoomed by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.back), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                if (images.size > 1) Text("${pager.currentPage + 1} / ${images.size}", color = Color(0xFFD6D6D0), fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }

            HorizontalPager(state = pager, userScrollEnabled = !zoomed, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                val img = images[page]
                val bmp = rememberNoteBitmap(store, img.file, ImageStore.MAX_SIDE)
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                fun setScale(v: Float) {
                    scale = v.coerceIn(1f, 6f)
                    if (scale <= 1.001f) { scale = 1f; offset = Offset.Zero }
                    zoomed = scale > 1f
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { setScale(if (scale > 1f) 1f else 2.5f) })
                        }
                        .pointerInput(Unit) {
                            // Two fingers zoom; one finger moves the picture only when zoomed in,
                            // otherwise it is left to the pager so you can swipe to the next picture.
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size >= 2) {
                                        setScale(scale * event.calculateZoom())
                                        offset += event.calculatePan()
                                        event.changes.forEach { it.consume() }
                                    } else if (scale > 1f) {
                                        offset += event.calculatePan()
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (bmp == null) CircularProgressIndicator(color = Color.White)
                    else Image(
                        bmp, null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale; scaleY = scale
                            translationX = offset.x; translationY = offset.y
                        },
                    )
                }
            }

            val current = images.getOrNull(pager.currentPage)
            if (current != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1C1C1B), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 16.dp),
                ) {
                    ViewerAction(Icons.Outlined.Draw, stringResource(R.string.mark_up), highlight = true, enabled = true, modifier = Modifier.weight(1f)) {
                        onMarkup(current)
                    }
                    ViewerAction(Icons.Outlined.TextSnippet, stringResource(R.string.grab_text), highlight = false, enabled = !busy, busy = busy, modifier = Modifier.weight(1f)) {
                        onGrabText(current)
                    }
                    ViewerAction(Icons.Outlined.Delete, stringResource(R.string.delete), highlight = false, enabled = true, modifier = Modifier.weight(1f)) {
                        onDelete(current)
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlight: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val fg = if (highlight) Color(0xFF151515) else Color.White
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (highlight) Color(0xFFF2C94C) else Color(0xFF2A2A27),
        contentColor = fg,
        modifier = modifier.height(64.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = fg)
            else Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, fontSize = 13.sp, fontWeight = if (highlight) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
        }
    }
}
