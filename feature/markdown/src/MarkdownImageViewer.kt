package moe.yumeyuka.yumehub.feature.markdown

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.yumeyuka.yumehub.locale.LocalAppStrings

/** Restrict panning to the parts of a fitted image that overflow the viewport after zoom. */
internal fun imagePanOffset(viewport: IntSize, aspect: Float, zoom: Float, pan: Offset): Offset {
    if (aspect <= 0f || zoom <= 1f) return Offset.Zero
    val width = minOf(viewport.width.toFloat(), viewport.height * aspect)
    val height = minOf(viewport.height.toFloat(), viewport.width / aspect)
    val dx = ((width * zoom - viewport.width) / 2f).coerceAtLeast(0f)
    val dy = ((height * zoom - viewport.height) / 2f).coerceAtLeast(0f)
    return Offset(
        if (dx == 0f) 0f else pan.x.coerceIn(-dx, dx),
        if (dy == 0f) 0f else pan.y.coerceIn(-dy, dy),
    )
}

/** Leave short touches to the original link and scroll handlers. */
internal fun Modifier.openImageOnLongPress(label: String, open: () -> Unit): Modifier = semantics {
    onLongClick(label) {
        open()
        true
    }
}
    .pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Linked images sit inside a clickable text span. Observe before the parent consumes
            // the press, and claim only a stationary long press, including its release.
            val cancelled =
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pointer = event.changes.singleOrNull() ?: break
                        if (
                            !pointer.pressed ||
                                pointer.id != down.id ||
                                pointer.isConsumed ||
                                (pointer.position - down.position).getDistance() >
                                    viewConfiguration.touchSlop
                        )
                            break
                    }
                    true
                }
            if (cancelled == true) return@awaitEachGesture
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            open()
        }
    }

@Composable
internal fun MarkdownImageViewer(
    onDismiss: () -> Unit,
    isCurrent: () -> Boolean,
    image: @Composable (Modifier, (Int, Int) -> Unit) -> Unit,
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    var aspect by remember { mutableFloatStateOf(0f) }
    var busy by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    fun export(destination: Uri?) {
        if (busy || !isCurrent() || aspect == 0f) return
        busy = true
        scope.launch {
            try {
                val frame = layer.toImageBitmap().asAndroidBitmap()
                if (!isCurrent()) return@launch
                val uri =
                    withContext(Dispatchers.IO) {
                        val target =
                            destination
                                ?: run {
                                    val dir = File(context.cacheDir, "markdown-share")
                                    dir.mkdirs()
                                    dir.listFiles()
                                        ?.sortedByDescending { it.lastModified() }
                                        ?.forEachIndexed { index, file ->
                                            if (
                                                index >= 7 ||
                                                    System.currentTimeMillis() -
                                                        file.lastModified() > 86400000L
                                            )
                                                file.delete()
                                        }
                                    FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.markdown.images",
                                        File(dir, "${UUID.randomUUID()}.png"),
                                    )
                                }
                        checkNotNull(context.contentResolver.openOutputStream(target)).use {
                            check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                        target
                    }
                if (!isCurrent()) return@launch
                if (destination == null) {
                    val intent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newRawUri("image", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    context.startActivity(Intent.createChooser(intent, strings.Markdown.ShareImage))
                } else
                    Toast.makeText(context, strings.Markdown.ImageSaved, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, strings.Markdown.ExportFailed, Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri
            ->
            if (uri != null) export(uri)
        }
    // Dialog lives in a separate layout tree; never register its text in the document selection.
    DisableSelection {
        Dialog(
            onDismiss,
            properties =
                DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDismiss) {
                        Text(strings.Common.Close, color = Color.White)
                    }
                    TextButton(
                        onClick = { save.launch("Yumehub-${System.currentTimeMillis()}.png") },
                        enabled = aspect > 0f && !busy,
                    ) {
                        Text(
                            strings.Markdown.SaveImage,
                            color = if (aspect > 0f && !busy) Color.White else Color.Gray,
                        )
                    }
                    TextButton(onClick = { export(null) }, enabled = aspect > 0f && !busy) {
                        Text(
                            strings.Markdown.ShareImage,
                            color = if (aspect > 0f && !busy) Color.White else Color.Gray,
                        )
                    }
                }
                BoxWithConstraints(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .onSizeChanged { offset = imagePanOffset(it, aspect, zoom, offset) }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { position ->
                                    zoom = if (zoom > 1f) 1f else 2f
                                    val pan = Offset(size.width / 2f, size.height / 2f) - position
                                    offset = imagePanOffset(size, aspect, zoom, pan)
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { center, pan, scale, _ ->
                                val next = (zoom * scale).coerceIn(1f, 6f)
                                val focus = center - Offset(size.width / 2f, size.height / 2f)
                                val moved = focus + (offset - focus) * (next / zoom) + pan
                                offset = imagePanOffset(size, aspect, next, moved)
                                zoom = next
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val ratio = aspect.takeIf { it > 0f } ?: 1f
                    val width = minOf(maxWidth, maxHeight * ratio).coerceAtLeast(1.dp)
                    image(
                        Modifier.size(width, (width / ratio).coerceAtLeast(1.dp))
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offset.x
                                translationY = offset.y
                            }
                            .drawWithContent {
                                layer.record { this@drawWithContent.drawContent() }
                                drawLayer(layer)
                            },
                    ) { w, h ->
                        if (w > 0 && h > 0) aspect = w.toFloat() / h
                    }
                }
            }
        }
    }
}
