package moe.yumeyuka.yumehub.feature.markdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.core.GlasmioTheme
import java.net.URI
import kotlinx.coroutines.launch
import moe.yumeyuka.markdown.compose.HtmlStyles
import moe.yumeyuka.markdown.compose.NativeHtmlActions
import moe.yumeyuka.markdown.compose.NativeHtmlDocument
import moe.yumeyuka.markdown.compose.NativeHtmlViewport
import moe.yumeyuka.markdown.core.isSafeHtmlMailto
import moe.yumeyuka.yumehub.data.markdown.GithubMarkdownRepository
import moe.yumeyuka.yumehub.ui.component.LocalMarkdownSelectionHosted
import moe.yumeyuka.yumehub.ui.component.MarkdownActions
import moe.yumeyuka.yumehub.ui.component.MarkdownBlockDocument
import moe.yumeyuka.yumehub.ui.component.MarkdownContent
import moe.yumeyuka.yumehub.ui.component.MarkdownRenderer
import org.koin.compose.koinInject

val nativeMarkdownRenderer: MarkdownRenderer = NativeMarkdownRenderer

/** 正文与 HTML 布局由 Compose 排版。SVG 使用原生动画或 resvg 位图。 */
internal object NativeMarkdownRenderer : MarkdownRenderer {
    @Composable
    override fun OfflineLibrary(onDismiss: () -> Unit) = MarkdownOfflineLibrary(onDismiss)

    @Composable
    override fun Render(
        content: MarkdownContent,
        modifier: Modifier,
        actions: MarkdownActions,
    ) {
        val repository: GithubMarkdownRepository = koinInject()
        val session = rememberMarkdownSession(repository)
        key(
            repository,
            session.revision,
            content.nodeId,
            content.pageUrl,
            content.repositoryRootUrl,
            content.ref,
            content.readme,
            content.preview,
            GlasmioTheme.colors.isDark,
            actions.onTaskChanged != null,
            actions.onCommitSuggestion != null,
        ) {
            MarkdownSurface(
                content = content,
                modifier = modifier,
                actions = actions,
                repository = repository,
                isCurrentAccount = session.isCurrent,
            )
        }
    }

    @Composable
    override fun Preview(
        content: MarkdownContent,
        visible: Boolean,
        contentPadding: PaddingValues,
        modifier: Modifier,
        actions: MarkdownActions,
    ) {
        val repository: GithubMarkdownRepository = koinInject()
        val session = rememberMarkdownSession(repository)
        key(
            repository,
            session.revision,
            content.pageUrl,
            content.repositoryRootUrl,
            GlasmioTheme.colors.isDark,
            actions.onTaskChanged != null,
            actions.onCommitSuggestion != null,
        ) {
            MarkdownSurface(
                content = content,
                visible = visible,
                viewport = true,
                contentPadding = contentPadding,
                modifier = modifier,
                actions = actions,
                repository = repository,
                isCurrentAccount = session.isCurrent,
            )
        }
    }

    @Composable
    override fun rememberBlockDocument(
        content: MarkdownContent,
        actions: MarkdownActions,
        onJumpToAnchor: ((String) -> Unit)?,
    ): MarkdownBlockDocument = rememberNativeMarkdownBlockDocument(content, actions, onJumpToAnchor)
}

/** 所有库回调都在适配边界重新核对会话、文档和 HTML 版本。 */
@Composable
internal fun NativeMarkdownBoundContent(
    state: NativeMarkdownDocumentState,
    document: NativeMarkdownDocument,
    style: HtmlStyles,
    modifier: Modifier,
    actions: MarkdownActions,
    isCurrentAccount: () -> Boolean,
    visible: Boolean = true,
    viewport: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(),
    scrollToAnchor: String? = null,
    onReady: (NativeMarkdownRevision) -> Unit = {},
    onRenderFailure: (NativeMarkdownRevision) -> Unit = {},
): NativeMarkdownBinding {
    val binding =
        rememberNativeMarkdownBinding(
            state = state,
            document = document,
            actions = actions,
            isCurrentAccount = isCurrentAccount,
            visible = visible,
            scrollToAnchor = scrollToAnchor,
            onReady = onReady,
            onRenderFailure = onRenderFailure,
        )
    val resumed = rememberNativeMarkdownResumed()
    val slots =
        rememberNativeMarkdownSlots(
            isCurrentDocument = binding.ownsDocument,
            isInteractive = binding.allowsInteraction,
            mediaActive = binding.allowsInteraction() && resumed,
            resourceRevision = document.revision,
            cacheNamespace = document.cacheNamespace,
        )
    if (viewport) {
        val listState = rememberLazyListState()
        Box(modifier) {
            NativeHtmlViewport(
                content = document.content,
                style = style,
                modifier = Modifier.fillMaxSize(),
                listState = listState,
                tools = { blocks ->
                    if (visible)
                        Box(
                            Modifier.align(Alignment.TopEnd)
                                .zIndex(1f)
                                .padding(
                                    top = contentPadding.calculateTopPadding() + 4.dp,
                                    end = 8.dp,
                                ),
                        ) {
                            MarkdownReadingTools(
                                blocks,
                                document.request,
                                listState,
                                0,
                                scrollToAnchor,
                                binding.ownsDocument,
                            )
                        }
                },
                actions = binding.actions,
                slots = slots,
                contentPadding = contentPadding,
                scrollToAnchor = binding.scrollToAnchor,
                documentRevision = document.revision,
            )
        }
    } else {
        NativeHtmlDocument(
            content = document.content,
            style = style,
            modifier = modifier,
            actions = binding.actions,
            slots = slots,
            scrollToAnchor = binding.scrollToAnchor,
            documentRevision = document.revision,
            hostedSelection = LocalMarkdownSelectionHosted.current,
        )
    }
    return binding
}

internal class NativeMarkdownBinding(
    val actions: NativeHtmlActions,
    val ownsDocument: () -> Boolean,
    val allowsInteraction: () -> Boolean,
    val scrollToAnchor: String?,
)

/** 绑定同时拥有控件回调与失效条件，旧业务事件不依赖 Compose Modifier 的存活状态。 */
@Composable
internal fun rememberNativeMarkdownBinding(
    state: NativeMarkdownDocumentState,
    document: NativeMarkdownDocument,
    actions: MarkdownActions,
    isCurrentAccount: () -> Boolean,
    visible: Boolean,
    scrollToAnchor: String?,
    onReady: (NativeMarkdownRevision) -> Unit,
    onRenderFailure: (NativeMarkdownRevision) -> Unit,
): NativeMarkdownBinding {
    val latestState by rememberUpdatedState(state)
    val latestAccount by rememberUpdatedState(isCurrentAccount)
    val latestActions by rememberUpdatedState(actions)
    val latestVisible by rememberUpdatedState(visible)
    val latestReady by rememberUpdatedState(onReady)
    val latestFailure by rememberUpdatedState(onRenderFailure)
    val scope = rememberCoroutineScope()
    val mount = remember { NativeMarkdownMount() }
    DisposableEffect(mount) { onDispose { mount.active = false } }
    var anchor by remember { mutableStateOf<String?>(null) }
    var documentFatal by remember(document.revision) { mutableStateOf(false) }
    var laidOut by remember(document.revision) { mutableStateOf(false) }
    val ownsDocument =
        remember(document.revision, mount) {
            { mount.active && latestAccount() && latestState.owns(document) }
        }
    val allowsInteraction =
        remember(document.revision, mount) {
            {
                ownsDocument() &&
                    latestState.allowsInteraction(document) &&
                    latestVisible &&
                    !documentFatal
            }
        }
    LaunchedEffect(document.revision, scrollToAnchor) {
        anchor = scrollToAnchor.takeIf { ownsDocument() }
    }
    val canTask = actions.onTaskChanged != null && allowsInteraction()
    val canCommit = actions.onCommitSuggestion != null && allowsInteraction()
    val nativeActions =
        remember(document.revision, mount, canTask, canCommit) {
            NativeHtmlActions(
                onOpenLink = { href ->
                    if (allowsInteraction()) {
                        val local = nativeMarkdownLocalAnchor(href, document.request.pageUrl)
                        if (local != null) {
                            scope.launch {
                                // 先消费旧请求，同一锚点被再次点击时也会重新定位。
                                anchor = null
                                withFrameNanos {}
                                if (allowsInteraction()) anchor = local
                            }
                        } else if (nativeMarkdownHttpsUri(href) != null || isSafeHtmlMailto(href)) {
                            latestActions.onOpenLink(href)
                        }
                    }
                },
                onTaskChanged =
                    if (canTask) {
                        { position, checked ->
                            if (allowsInteraction()) {
                                latestActions.onTaskChanged?.invoke(position, checked)
                            }
                        }
                    } else null,
                onCommitSuggestion =
                    if (canCommit) {
                        { suggestionId, html ->
                            if (allowsInteraction()) {
                                latestActions.onCommitSuggestion?.invoke(suggestionId, html)
                            }
                        }
                    } else null,
                onReady = {
                    if (ownsDocument() && !documentFatal && !laidOut) {
                        laidOut = true
                        latestReady(document.revision)
                    }
                },
                onError = { issue ->
                    if (ownsDocument() && issue.isDocumentFatal) {
                        documentFatal = true
                        latestFailure(document.revision)
                    }
                },
            )
        }
    return remember(nativeActions, ownsDocument, allowsInteraction, anchor) {
        NativeMarkdownBinding(
            nativeActions,
            ownsDocument,
            allowsInteraction,
            anchor,
        )
    }
}

private class NativeMarkdownMount {
    @Volatile var active = true
}

internal fun nativeMarkdownHttpsUri(value: String): URI? = runCatching {
    URI(value)
}
    .getOrNull()
    ?.takeIf { uri ->
        uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
    }

internal fun nativeMarkdownLocalAnchor(href: String, pageUrl: String?): String? {
    if (href.startsWith('#')) return href
    val target = nativeMarkdownHttpsUri(href) ?: return null
    val page = pageUrl?.let(::nativeMarkdownHttpsUri) ?: return null
    if (
        target.host.equals(page.host, true) &&
            target.port == page.port &&
            target.rawPath.orEmpty().trimEnd('/') == page.rawPath.orEmpty().trimEnd('/') &&
            target.rawQuery == page.rawQuery
    ) {
        return target.rawFragment?.let { "#$it" }
    }
    return null
}
