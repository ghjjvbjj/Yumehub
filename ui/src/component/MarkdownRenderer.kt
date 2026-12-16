package moe.yumeyuka.yumehub.ui.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** 由 app 装配官方渲染 feature，ui 和页面不反向依赖具体实现 */
@Immutable
data class MarkdownContent(
    val text: String,
    val html: String? = null,
    val nodeId: String? = null,
    val pageUrl: String? = null,
    val repositoryRootUrl: String? = null,
    val preview: Boolean = false,
    val readme: Boolean = false,
    val ref: String? = null,
    val scrollToAnchor: String? = null,
    val transparentBackground: Boolean = false,
    val compactBodyTypography: Boolean = false,
)

@Immutable
data class MarkdownActions(
    val onOpenLink: (String) -> Unit,
    val onTaskChanged: ((position: Int, checked: Boolean) -> Unit)? = null,
    val onCommitSuggestion: ((suggestionId: String, previewHtml: String) -> Unit)? = null,
    val onReady: (() -> Unit)? = null,
)

/** 已解析文档的块级虚拟化句柄，供宿主 LazyColumn 将顶层块拆分为独立条目。 */
@Stable
interface MarkdownBlockDocument {
    val ready: Boolean
    val loading: Boolean
    val blockCount: Int
    val documentKey: Any?

    fun blockKey(index: Int): Any

    fun blockContentType(index: Int): Any = "markdown-block"

    fun anchorBlockIndex(anchor: String): Int?

    fun expandAncestorsForAnchor(anchor: String)

    @Composable fun ReadingTools(listState: LazyListState, startIndex: Int, anchor: String?) {}

    @Composable fun Block(index: Int, modifier: Modifier)

    @Composable fun Fallback(modifier: Modifier)
}

interface MarkdownRenderer {
    @Composable fun OfflineLibrary(onDismiss: () -> Unit) {}

    @Composable
    fun Render(
        content: MarkdownContent,
        modifier: Modifier,
        actions: MarkdownActions,
    )

    /** 编辑器预览：铺满给定区域、在自身视口内滚动。[visible] 为 false 时仍保持放置和绘制， 由调用方用 z 序遮住，渲染器只暂停媒体，不暂停正文。 */
    @Composable
    fun Preview(
        content: MarkdownContent,
        visible: Boolean,
        contentPadding: PaddingValues,
        modifier: Modifier,
        actions: MarkdownActions,
    )

    /** 长文档块级虚拟化：将顶层块拆给外层 LazyColumn，彻底消除单条目高度与横滑限制。 */
    @Composable
    fun rememberBlockDocument(
        content: MarkdownContent,
        actions: MarkdownActions,
        onJumpToAnchor: ((String) -> Unit)? = null,
    ): MarkdownBlockDocument
}

val LocalMarkdownRenderer = staticCompositionLocalOf<MarkdownRenderer?> { null }

/** 为 true 时表示外层列表已挂载统一 SelectionContainer，正文块不再嵌套独立选择容器以支持跨块连续划选。 */
val LocalMarkdownSelectionHosted = staticCompositionLocalOf { false }
