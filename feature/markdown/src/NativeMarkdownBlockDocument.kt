package moe.yumeyuka.yumehub.feature.markdown

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.neoruaa.glasmio.core.GlasmioTheme
import moe.yumeyuka.markdown.compose.NativeHtmlBlockItem
import moe.yumeyuka.markdown.compose.NativeHtmlBlocksState
import moe.yumeyuka.markdown.compose.rememberNativeHtmlBlocksState
import moe.yumeyuka.yumehub.data.markdown.GithubMarkdownRepository
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.LocalMarkdownSelectionHosted
import moe.yumeyuka.yumehub.ui.component.MarkdownActions
import moe.yumeyuka.yumehub.ui.component.MarkdownBlockDocument
import moe.yumeyuka.yumehub.ui.component.MarkdownContent
import moe.yumeyuka.yumehub.ui.navigation.LocalAppPageHost
import moe.yumeyuka.yumehub.ui.navigation.LocalRouteEntryReady
import org.koin.compose.koinInject

@Composable
internal fun rememberNativeMarkdownBlockDocument(
    content: MarkdownContent,
    actions: MarkdownActions,
    onJumpToAnchor: ((String) -> Unit)? = null,
): MarkdownBlockDocument {
    val repository: GithubMarkdownRepository = koinInject()
    val session = rememberMarkdownSession(repository)
    val dark = GlasmioTheme.colors.isDark
    return key(
        repository,
        session.revision,
        content.nodeId,
        content.pageUrl,
        content.repositoryRootUrl,
        content.ref,
        content.readme,
        content.preview,
        dark,
        actions.onTaskChanged != null,
        actions.onCommitSuggestion != null,
    ) {
        rememberScopedNativeMarkdownBlockDocument(
            content = content,
            actions = actions,
            repository = repository,
            isCurrentAccount = session.isCurrent,
            onJumpToAnchor = onJumpToAnchor,
        )
    }
}

@Composable
private fun rememberScopedNativeMarkdownBlockDocument(
    content: MarkdownContent,
    actions: MarkdownActions,
    repository: GithubMarkdownRepository,
    isCurrentAccount: () -> Boolean,
    onJumpToAnchor: ((String) -> Unit)?,
): MarkdownBlockDocument {
    val page = LocalAppPageHost.current
    val active = page?.isCurrent != false
    val routeReady = LocalRouteEntryReady.current
    val strings = LocalAppStrings.current
    val state =
        rememberNativeMarkdownDocument(
            content = content,
            repository = repository,
            isCurrentAccount = isCurrentAccount,
            requestEnabled = routeReady && active,
        )
    val document = state.document
    val style =
        if (routeReady || document != null) {
            rememberNativeMarkdownStyles(
                content.transparentBackground,
                state.revision,
                content.compactBodyTypography,
            )
        } else null
    var renderFailed by remember(state.revision) { mutableStateOf(false) }
    val failureMessage =
        when {
            renderFailed || style?.failed == true || state.failure == NativeMarkdownFailure.PARSE ->
                strings.Markdown.RenderingFailed
            state.failure == NativeMarkdownFailure.NETWORK -> strings.Repository.NetworkFailed
            state.failure == NativeMarkdownFailure.FETCH -> strings.Markdown.LoadFailed
            else -> null
        }
    val latestJump by rememberUpdatedState(onJumpToAnchor)
    val latestOnReady by rememberUpdatedState(actions.onReady)
    val resolvedStyles = style?.styles
    val jumpToAnchor: (String) -> Unit = remember { { anchor -> latestJump?.invoke(anchor) } }
    val blocksState: NativeHtmlBlocksState? =
        if (document != null && resolvedStyles != null && failureMessage == null) {
            val binding =
                rememberNativeMarkdownBinding(
                    state = state,
                    document = document,
                    actions = actions,
                    isCurrentAccount = isCurrentAccount,
                    visible = active,
                    scrollToAnchor = content.scrollToAnchor,
                    onReady = { latestOnReady?.invoke() },
                    onRenderFailure = { revision ->
                        if (isCurrentAccount() && revision === state.revision) renderFailed = true
                    },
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
            val anchoredActions =
                remember(binding.actions, document.request.pageUrl) {
                    binding.actions.copy(
                        onOpenLink = { href ->
                            val local = nativeMarkdownLocalAnchor(href, document.request.pageUrl)
                            if (local != null && latestJump != null) {
                                latestJump?.invoke(local)
                            } else {
                                binding.actions.onOpenLink(href)
                            }
                        },
                    )
                }
            rememberNativeHtmlBlocksState(
                content = document.content,
                style = resolvedStyles,
                actions = anchoredActions,
                slots = slots,
                onOpenAnchor = jumpToAnchor,
                documentRevision = document.revision,
            )
        } else null

    val isReady = blocksState != null && failureMessage == null
    val isLoading = !isReady && failureMessage == null
    LaunchedEffect(state.revision, isReady) {
        if (isReady && isCurrentAccount()) latestOnReady?.invoke()
    }
    return remember(state.revision, blocksState, isReady, isLoading, failureMessage) {
        NativeMarkdownBlockDocumentImpl(
            blocksState = blocksState,
            document = document,
            isCurrent = isCurrentAccount,
            ready = isReady,
            loading = isLoading,
            documentKey = state.revision,
            failureMessage = failureMessage,
        )
    }
}

private class NativeMarkdownBlockDocumentImpl(
    private val blocksState: NativeHtmlBlocksState?,
    private val document: NativeMarkdownDocument?,
    private val isCurrent: () -> Boolean,
    override val ready: Boolean,
    override val loading: Boolean,
    override val documentKey: Any?,
    private val failureMessage: String?,
) : MarkdownBlockDocument {
    override val blockCount: Int = blocksState?.slices?.size ?: 0

    @Composable
    override fun ReadingTools(listState: LazyListState, startIndex: Int, anchor: String?) {
        if (blocksState != null && document != null) {
            MarkdownReadingTools(
                blocksState,
                document.request,
                listState,
                startIndex,
                anchor,
                isCurrent,
            )
        }
    }

    override fun blockKey(index: Int): Any =
        blocksState?.slices?.getOrNull(index)?.key ?: "empty:$index"

    override fun blockContentType(index: Int): Any =
        blocksState?.contentType(index) ?: "markdown-empty"

    override fun anchorBlockIndex(anchor: String): Int? = blocksState?.resolveAnchorIndex(anchor)

    override fun expandAncestorsForAnchor(anchor: String) {
        blocksState?.expandAncestorsForAnchor(anchor)
    }

    @Composable
    override fun Block(index: Int, modifier: Modifier) {
        val state = blocksState ?: return
        NativeHtmlBlockItem(
            state = state,
            index = index,
            modifier = modifier,
            hostedSelection = LocalMarkdownSelectionHosted.current,
        )
    }

    @Composable
    override fun Fallback(modifier: Modifier) {
        val message = failureMessage ?: return
        BasicText(
            text = message,
            modifier = modifier.fillMaxWidth(),
            style =
                GlasmioTheme.textStyles.footnote.copy(color = GlasmioTheme.colors.secondaryContent),
        )
    }
}
