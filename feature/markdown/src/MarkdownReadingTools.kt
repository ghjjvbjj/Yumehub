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
    if (readable) {
        val positionKey by
            produceState<String?>(null, namespace, url, request.ref, html) {
                value =
                    withContext(Dispatchers.Default) {
                        svgContentHash("$namespace\n$url\n${request.ref}\n$html")
                    }
            }
        positionKey?.let { key ->
            val prefs =
                remember(context) {
                    context.getSharedPreferences("markdown-reading", Context.MODE_PRIVATE)
                }
            LaunchedEffect(key, list, start) {
                if (
                    anchor == null &&
                        list.firstVisibleItemIndex == 0 &&
                        list.firstVisibleItemScrollOffset == 0
                ) {
                    val saved = prefs.getLong(key, -1L)
                    val index = (saved ushr 32).toInt()
                    if (saved >= 0 && index in blocks.slices.indices)
                        list.scrollToItem(index + start, saved.toInt().coerceAtLeast(0))
                }
            }
            DisposableEffect(key, list, start) {
                onDispose {
                    if (latest()) {
                        val index = list.firstVisibleItemIndex - start
                        val edit = prefs.edit()
                        if (index in blocks.slices.indices)
                            edit.putLong(
                                key,
                                (index.toLong() shl 32) or
                                    list.firstVisibleItemScrollOffset.toLong(),
                            )
                        else edit.remove(key)
                        if (prefs.all.size >= 128 && !prefs.contains(key))
                            prefs.all.keys.firstOrNull()?.let { edit.remove(it) }
                        edit.apply()
                    }
                }
            }
        }
    }
    var show by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    FilledTonalIconButton(onClick = { show = true }, modifier = Modifier.size(40.dp)) {
        AppIcon(Lucide.List, contentDescription = labels.ReadingTools, size = 20.dp)
    }
    if (!show) return
    val headings = remember(blocks.slices, dark) { nativeHtmlHeadings(blocks.slices, dark) }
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
