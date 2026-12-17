package moe.yumeyuka.yumehub.feature.markdown

import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.core.GlasmioTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.yumeyuka.markdown.compose.*
import moe.yumeyuka.markdown.core.GithubHtmlParser
import moe.yumeyuka.markdown.core.HtmlDocument
import moe.yumeyuka.markdown.core.HtmlParseOptions
import moe.yumeyuka.yumehub.data.markdown.GithubMarkdownRepository
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.MarkdownContent
import org.koin.compose.koinInject

@Composable
internal fun MarkdownOfflineLibrary(onDismiss: () -> Unit) {
    val repository: GithubMarkdownRepository = koinInject()
    val session = rememberMarkdownSession(repository)
    val strings = LocalAppStrings.current
    val labels = strings.Markdown
    val context = LocalContext.current
    val namespace = repository.offlineNamespace
    key(session.revision, namespace) {
        val store = remember { namespace?.let { context.archive(it) } }
        val scope = rememberCoroutineScope()
        var entries by remember { mutableStateOf<List<ArchiveEntry>?>(null) }
        var selected by remember { mutableStateOf<ArchiveEntry?>(null) }
        var deleting by remember { mutableStateOf<ArchiveEntry?>(null) }
        LaunchedEffect(store) { entries = withContext(Dispatchers.IO) { store?.list().orEmpty() } }
        fun back() {
            if (selected == null) onDismiss() else selected = null
        }
        Dialog(::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                Modifier.fillMaxSize()
                    .background(GlasmioTheme.colors.elevatedBackground)
                    .systemBarsPadding(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = ::back) {
                        Text(if (selected == null) strings.Common.Close else strings.Common.Back)
                    }
                    Text(
                        labels.Offline,
                        style = GlasmioTheme.textStyles.body,
                        modifier = Modifier.weight(1f),
                    )
                }
                val entry = selected
                if (entry != null && store != null) OfflineReader(store, entry, session.isCurrent)
                else if (entries == null) CircularProgressIndicator()
                else
                    LazyColumn(contentPadding = PaddingValues(20.dp)) {
                        if (entries.isNullOrEmpty())
                            item { Text(labels.OfflineEmpty, style = GlasmioTheme.textStyles.body) }
                        items(entries.orEmpty(), key = { it.file.name }) { item ->
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { selected = item }
                                    .padding(vertical = 12.dp),
                            ) {
                                Text(item.title, style = GlasmioTheme.textStyles.body)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        labels.OfflineSaved.format(item.saved, item.total) +
                                            " · " +
                                            Formatter.formatShortFileSize(
                                                context,
                                                item.file.length(),
                                            ),
                                        Modifier.weight(1f),
                                        style = GlasmioTheme.textStyles.footnote,
                                    )
                                    TextButton(onClick = { deleting = item }) {
                                        Text(labels.RemoveOffline)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
            }
        }
        deleting?.let { entry ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(labels.RemoveOffline) },
                text = { Text(entry.title) },
                dismissButton = {
                    TextButton(onClick = { deleting = null }) { Text(strings.Common.Cancel) }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            deleting = null
                            scope.launch {
                                entries =
                                    withContext(Dispatchers.IO) {
                                        store?.remove(entry)
                                        store?.list().orEmpty()
                                    }
                            }
                        },
                    ) {
                        Text(strings.Common.Confirm)
                    }
                },
            )
        }
    }
}

@Composable
private fun OfflineReader(store: MarkdownArchive, entry: ArchiveEntry, current: () -> Boolean) {
    val strings = LocalAppStrings.current.Markdown
    val state = rememberNativeMarkdownStyles()
    var failed by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf<Pair<MarkdownContent, HtmlDocument>?>(null) }
    LaunchedEffect(entry) {
        try {
            loaded =
                withContext(Dispatchers.IO) {
                    val page = store.read(entry)
                    val content =
                        MarkdownContent(
                            "",
                            html = page.html,
                            pageUrl = page.url,
                            repositoryRootUrl = page.root,
                            ref = page.ref,
                            readme = page.readme,
                        )
                    content to
                        GithubHtmlParser.parse(
                            page.html,
                            HtmlParseOptions(page.url, page.root, page.readme, page.ref),
                        )
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    if (failed || state.failed) {
        Text(strings.OfflineFailed)
        return
    }
    val document = loaded
    val style = state.styles
    if (document == null || style == null) {
        CircularProgressIndicator()
        return
    }
    val resumed = rememberNativeMarkdownResumed()
    val slots =
        remember(entry, resumed) {
            NativeHtmlSlots(
                image = { request, modifier ->
                    key(request.nodeKey, request.url, request.svg) {
                        ArchivedImage(store, entry, request, modifier, current, resumed)
                    }
                },
            )
        }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        NativeHtmlViewport(
            document.second,
            style,
            slots = slots,
            listState = list,
            contentPadding = PaddingValues(16.dp),
            tools = { blocks ->
                Box(
                    Modifier.align(Alignment.TopEnd).padding(end = 8.dp).then(Modifier.zIndex(1f)),
                ) {
                    MarkdownReadingTools(
                        blocks,
                        document.first,
                        list,
                        0,
                        null,
                        current,
                        offline = true,
                    )
                }
            },
        )
    }
}

@Composable
private fun ArchivedImage(
    store: MarkdownArchive,
    entry: ArchiveEntry,
    request: NativeHtmlImageRequest,
    modifier: Modifier,
    current: () -> Boolean,
    active: Boolean,
) {
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var svg by remember { mutableStateOf<NativeMarkdownImageSource.Svg?>(null) }
    var failed by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(request)
    LaunchedEffect(entry) {
        try {
            val asset =
                withContext(Dispatchers.IO) {
                    request.svg?.let { ArchiveAsset(true, it.toByteArray()) }
                        ?: store.asset(entry, request.url)
                }
            if (asset == null) failed = true
            else if (asset.svg) {
                svg =
                    parseNativeMarkdownSvg(asset.bytes.decodeToString())
                        as? NativeMarkdownImageSource.Svg
                failed = svg == null
            } else {
                bitmap =
                    withContext(Dispatchers.Default) {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        val bytes = asset.bytes
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        val w = opts.outWidth
                        val h = opts.outHeight
                        opts.inJustDecodeBounds = false
                        opts.inSampleSize = 1
                        while (maxOf(w, h) / opts.inSampleSize > 2048) opts.inSampleSize *= 2
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
                    }
                failed = bitmap == null
                bitmap?.let { latest.onIntrinsicSize?.invoke(it.width, it.height) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val strings = LocalAppStrings.current.Markdown
    var open by remember { mutableStateOf(false) }
    val draw: @Composable (Modifier, NativeHtmlImageRequest, Boolean) -> Unit =
        { target, req, visible ->
            val vector = svg
            val raster = bitmap
            when {
                vector != null ->
                    NativeMarkdownSvgImage(req, target, vector, current, { active && visible })
                raster != null -> Image(raster, req.alt, target)
                failed -> Text(req.alt?.takeIf { it.isNotBlank() } ?: strings.MissingImage, target)
                else -> Box(target)
            }
        }
    draw(
        modifier.openImageOnLongPress(strings.ViewImage) {
            if (bitmap != null || svg != null) open = true
        },
        request,
        !open,
    )
    if (open)
        MarkdownImageViewer({ open = false }, current) { target, report ->
            LaunchedEffect(bitmap) { bitmap?.let { report(it.width, it.height) } }
            draw(target, request.copy(onIntrinsicSize = report), true)
        }
}
