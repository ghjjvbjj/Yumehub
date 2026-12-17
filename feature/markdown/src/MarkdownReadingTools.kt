package moe.yumeyuka.yumehub.feature.markdown

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.yumeyucca.lucide.List
import io.github.yumeyucca.lucide.Lucide
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.yumeyuka.markdown.compose.*
import moe.yumeyuka.yumehub.data.markdown.GithubMarkdownRepository
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.AppIcon
import moe.yumeyuka.yumehub.ui.component.MarkdownContent
import org.koin.compose.koinInject

internal fun Context.archive(namespace: String) =
    MarkdownArchive(File(noBackupFilesDir, "markdown-offline"), namespace)

@Composable
internal fun MarkdownReadingTools(
    blocks: NativeHtmlBlocksState,
    request: MarkdownContent,
    list: LazyListState,
    start: Int,
    anchor: String?,
    current: () -> Boolean,
    offline: Boolean = false,
) {
    val repository: GithubMarkdownRepository = koinInject()
    val namespace = repository.offlineNamespace
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val labels = strings.Markdown
    val density = LocalDensity.current.density
    val width = LocalConfiguration.current.screenWidthDp.toFloat()
    val scope = rememberCoroutineScope()
    val dark = blocks.style.palette.isDark
    val url = request.pageUrl
    val html = request.html
    val readable =
        !request.preview && !url.isNullOrBlank() && !html.isNullOrBlank() && namespace != null
    val latest by rememberUpdatedState(current)
    var show by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var prepared by remember(blocks.slices, dark) { mutableStateOf<ReadingSections?>(null) }
    val sections = prepared
    if (sections == null && (readable || show)) {
        LaunchedEffect(blocks.slices, dark) {
            prepared =
                withContext(Dispatchers.Default) {
                    ReadingSections(nativeHtmlHeadings(blocks.slices, dark))
                }
        }
    }
    if (readable && sections != null) {
        MarkdownReadingPositionEffect(
            blocks,
            sections,
            request,
            requireNotNull(namespace),
            list,
            start,
            anchor,
            current,
        )
    }
    FilledTonalIconButton(onClick = { show = true }, modifier = Modifier.size(40.dp)) {
        AppIcon(Lucide.List, contentDescription = labels.ReadingTools, size = 20.dp)
    }
    if (!show) return
    val headings = sections?.headings.orEmpty()
    // Dialog lives in a separate layout tree; never register its text in the document selection.
    DisableSelection {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(labels.ReadingTools) },
            text = {
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    item {
                        TextButton(
                            onClick = {
                                show = false
                                scope.launch { list.scrollToItem(0) }
                            },
                        ) {
                            Text(labels.Top)
                        }
                    }
                    if (readable && !offline)
                        item {
                            TextButton(
                                enabled = !saving,
                                onClick = {
                                    saving = true
                                    scope.launch {
                                        val notice =
                                            try {
                                                val result =
                                                    withContext(Dispatchers.IO) {
                                                        val images =
                                                            collectNativeHtmlImageCandidates(
                                                                blocks.document,
                                                                dark,
                                                                density,
                                                                width,
                                                            )
                                                        context
                                                            .archive(requireNotNull(namespace))
                                                            .save(
                                                                ArchivePage(
                                                                    requireNotNull(url),
                                                                    request.repositoryRootUrl,
                                                                    request.ref,
                                                                    request.readme,
                                                                    requireNotNull(html),
                                                                ),
                                                                images,
                                                                {
                                                                    latest() &&
                                                                        repository
                                                                            .offlineNamespace ==
                                                                            namespace
                                                                },
                                                                ::downloadArchiveImage,
                                                            )
                                                    }
                                                labels.OfflineSaved.format(
                                                    result.saved,
                                                    result.total,
                                                )
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                labels.OfflineFailed
                                            } finally {
                                                saving = false
                                            }
                                        if (latest())
                                            Toast.makeText(context, notice, Toast.LENGTH_LONG)
                                                .show()
                                    }
                                },
                            ) {
                                Text(if (saving) labels.Saving else labels.SaveOffline)
                            }
                            Text(labels.OfflineNote, style = MaterialTheme.typography.bodySmall)
                        }
                    if (headings.isNotEmpty())
                        item {
                            Text(
                                labels.Contents,
                                Modifier.padding(vertical = 12.dp),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    items(headings) { heading ->
                        Text(
                            heading.title,
                            Modifier.fillMaxWidth()
                                .clickable {
                                    show = false
                                    blocks.expandHeading(heading)
                                    scope.launch { list.scrollToItem(start + heading.block) }
                                }
                                .padding(
                                    start = 12.dp * (heading.level - 1),
                                    top = 12.dp,
                                    bottom = 12.dp,
                                ),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { show = false }) { Text(strings.Common.Close) }
            },
        )
    }
}

@Composable
internal fun MarkdownReadingPositionEffect(
    blocks: NativeHtmlBlocksState,
    sections: ReadingSections,
    request: MarkdownContent,
    namespace: String,
    list: LazyListState,
    start: Int,
    anchor: String?,
    current: () -> Boolean,
) {
    val context = LocalContext.current
    val prefs =
        remember(context) { context.getSharedPreferences("markdown-reading", Context.MODE_PRIVATE) }
    val url = requireNotNull(request.pageUrl)
    val key =
        remember(namespace, url, request.ref, request.readme) {
            readingKey(namespace, url, request.ref, request.readme)
        }
    val latest by rememberUpdatedState(current)
    val latestAnchor by rememberUpdatedState(anchor)
    val count = blocks.slices.size
    if (count == 0) return
    val save =
        remember(key, sections, start, list, prefs, count) {
            var last: String? = null
            var initialized = false
            fun save() {
                if (!latest()) return
                val index = list.firstVisibleItemIndex - start
                val offset = list.firstVisibleItemScrollOffset
                val value =
                    if (index in 0 until count && (start + index > 0 || offset > 0))
                        sections.encode(index, offset)
                    else null
                if (initialized && value == last) return
                initialized = true
                last = value
                val edit = prefs.edit()
                if (value == null) edit.remove(key)
                else {
                    if (!prefs.contains(key)) {
                        val entries = prefs.all
                        if (entries.size >= 128) entries.keys.firstOrNull()?.let { edit.remove(it) }
                    }
                    edit.putString(key, value)
                }
                edit.apply()
            }
            ::save
        }
    val ready = remember(save) { mutableStateOf(false) }
    LaunchedEffect(save) {
        val position =
            withContext(Dispatchers.IO) {
                val saved = prefs.getString(key, null)
                if (saved != null) sections.restore(saved, count)
                else if (prefs.all.values.any { it is Long }) {
                    // v1 used the complete HTML in its digest. Only pay that cost during migration.
                    val oldKey = svgContentHash("$namespace\n$url\n${request.ref}\n${request.html}")
                    val packed = prefs.getLong(oldKey, -1L)
                    val index = (packed ushr 32).toInt()
                    if (index in 0 until count && packed.toInt() >= 0) {
                        prefs
                            .edit()
                            .remove(oldKey)
                            .putString(key, sections.encode(index, packed.toInt()))
                            .apply()
                        ReadingPosition(index, packed.toInt())
                    } else null
                } else null
            }
        if (
            position != null &&
                latestAnchor == null &&
                latest() &&
                !list.isScrollInProgress &&
                list.firstVisibleItemIndex == 0 &&
                list.firstVisibleItemScrollOffset == 0
        ) {
            position.heading?.let(blocks::expandHeading)
            list.requestScrollToItem(start + position.index, position.offset)
        }
        ready.value = true
        snapshotFlow { list.isScrollInProgress }
            .drop(1)
            .collect { scrolling -> if (!scrolling) save() }
    }
    DisposableEffect(save) { onDispose { if (ready.value) save() } }
}
