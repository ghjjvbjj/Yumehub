package moe.yumeyuka.yumehub.ui.navigation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosPageHorizontalPadding
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderScrollState
import io.github.neoruaa.glasmio.scaffold.GlasmioPageBody
import io.github.neoruaa.glasmio.scaffold.GlasmioScaffold
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioFlingBehavior
import moe.yumeyuka.yumehub.ui.component.LocalMarkdownCardRetention
import moe.yumeyuka.yumehub.ui.component.LocalMarkdownSelectionHosted
import moe.yumeyuka.yumehub.ui.component.MarkdownCardRetention

/** 与 Glasmio Demo 相同，短列表也要能让首项大标题完整滚出。 */
@Composable
private fun rememberTitleScrollPadding(
    state: LazyListState,
    padding: PaddingValues,
): PaddingValues {
    val density = LocalDensity.current
    val minimumBottom by
        remember(state, density) {
            derivedStateOf {
                val layout = state.layoutInfo
                val items = layout.visibleItemsInfo
                val last = items.lastOrNull() ?: return@derivedStateOf 0.dp
                if (last.index != layout.totalItemsCount - 1) return@derivedStateOf 0.dp
                val firstBody =
                    items.getOrNull(1 - items.first().index) ?: return@derivedStateOf 0.dp
                val bodyHeight = last.offset + last.size - firstBody.offset
                with(density) { (layout.viewportEndOffset - bodyHeight).coerceAtLeast(0).toDp() }
            }
        }
    if (minimumBottom <= padding.calculateBottomPadding()) return padding
    return remember(padding, minimumBottom) {
        object : PaddingValues by padding {
            override fun calculateBottomPadding() = minimumBottom
        }
    }
}

@Composable
internal fun AppListPage(
    title: String,
    listState: LazyListState,
    bottomPadding: Dp,
    scrollState: GlasmioHeaderScrollState,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    smallTitle: String? = null,
    titleSuffix: String? = null,
    largeTitleOptions: LargeTitleOptions = LargeTitleOptions(),
    navigation: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    horizontalPadding: Dp = IosPageHorizontalPadding,
    itemSpacing: Dp = 10.dp,
    backgroundColor: Color? = null,
    contentHeader: (@Composable () -> Unit)? = null,
    bottomContent: (@Composable () -> Unit)? = null,
    viewportContent: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val pageBackground = backgroundColor ?: GlasmioTheme.colors.groupedBackground
    // 栈内的共享顶栏在正文之外取样。只有同页悬浮栏才需要不含自身的独立录制。
    val localBackdrop =
        if (
            GlasmioTheme.appearance.usesBackdrop &&
                (bottomContent != null || LocalPageHeader.current == null)
        )
            rememberLayerBackdrop()
        else null
    val barBackdrop = localBackdrop ?: LocalGlassBackdrop.current
    var bottomContentHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val effectiveBottomPadding =
        if (bottomContent == null) bottomPadding else floatingBottomInset(bottomPadding)
    val bottomClearance =
        if (bottomContent == null) 0.dp else with(density) { bottomContentHeight.toDp() }
    val markdownCards =
        if (viewportContent == null) remember(listState) { MarkdownCardRetention() } else null
    val headerBottom = LocalPageHeaderBottom.current
    CompositionLocalProvider(LocalMarkdownCardRetention provides markdownCards) {
        val body: @Composable (Dp) -> Unit = { top ->
            val padding =
                remember(top, horizontalPadding, effectiveBottomPadding, bottomClearance) {
                    PaddingValues(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = top,
                        bottom = effectiveBottomPadding + bottomClearance + 24.dp,
                    )
                }
            val listPadding =
                if (showTitle && viewportContent == null)
                    rememberTitleScrollPadding(listState, padding)
                else padding
            Box(Modifier.fillMaxSize()) {
                GlasmioPageBody(
                    contentPadding = listPadding,
                    scrollBarState = if (viewportContent == null) listState else null,
                    topBarBlurProgress = scrollState.scrollEdgeProgress,
                    backgroundColor = pageBackground,
                    backdrop = localBackdrop,
                ) { bodyPadding ->
                    val largeTitle: (@Composable () -> Unit)? =
                        if (showTitle) {
                            {
                                PageLargeTitle(
                                    largeTitle = title,
                                    largeTitleSuffix = titleSuffix,
                                    options = largeTitleOptions,
                                    collapseProgress = scrollState.collapseProgress,
                                    horizontalPadding = 4.dp,
                                )
                            }
                        } else null
                    if (viewportContent != null) {
                        Column(Modifier.fillMaxSize().padding(bodyPadding)) {
                            largeTitle?.invoke()
                            viewportContent()
                        }
                    } else {
                        PageRows(
                            listState = listState,
                            padding = bodyPadding,
                            horizontalPadding = horizontalPadding,
                            itemSpacing = itemSpacing,
                            largeTitle = largeTitle,
                            contentHeader = contentHeader,
                            content = content,
                        )
                    }
                }
                if (bottomContent != null) {
                    CompositionLocalProvider(LocalGlassBackdrop provides barBackdrop) {
                        Box(
                            Modifier.align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(bottom = effectiveBottomPadding)
                                .onSizeChanged { bottomContentHeight = it.height },
                        ) {
                            bottomContent()
                        }
                    }
                }
            }
        }
        if (headerBottom != null) {
            Box(modifier.fillMaxSize()) { body(headerBottom) }
        } else {
            GlasmioScaffold(
                modifier = modifier.fillMaxSize(),
                containerColor = pageBackground,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    CompositionLocalProvider(LocalGlassBackdrop provides barBackdrop) {
                        PageTopBar(
                            title = smallTitle ?: if (showTitle) title else "",
                            collapseProgress = scrollState.collapseProgress,
                            navigation = navigation,
                            actions = actions,
                        )
                    }
                },
            ) {
                body(it.calculateTopPadding() + 10.dp)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PageRows(
    listState: LazyListState,
    padding: PaddingValues,
    horizontalPadding: Dp,
    itemSpacing: Dp,
    largeTitle: (@Composable () -> Unit)?,
    contentHeader: (@Composable () -> Unit)?,
    content: LazyListScope.() -> Unit,
) {
    val active = LocalAppPageHost.current?.isCurrent != false
    val routeState = LocalAppPageState.current
    val section =
        remember(routeState, listState) {
            routeState?.contentStateKey(listState)
        }
    val sections = rememberSaveableStateHolder()
    val savedSections = rememberSaveable { arrayListOf<String>() }
    DisposableEffect(section) {
        if (section != null) {
            savedSections.remove(section)
            savedSections.add(section)
            if (savedSections.size > MaxKeyedListStates)
                sections.removeState(savedSections.removeAt(0))
        }
        onDispose {}
    }
    ScrollingListHeader(
        listState = listState,
        horizontalPadding = horizontalPadding,
        header = contentHeader,
    ) { headerHeight ->
        val body: @Composable () -> Unit = {
            val upstream = LocalBringIntoViewSpec.current
            val currentPadding = rememberUpdatedState(padding)
            val currentDensity = rememberUpdatedState(LocalDensity.current)
            val readingSpec =
                remember(upstream) {
                    ReadingBringIntoViewSpec(
                        upstream = upstream,
                        topPaddingPx = {
                            with(currentDensity.value) {
                                currentPadding.value.calculateTopPadding().toPx()
                            }
                        },
                        bottomPaddingPx = {
                            with(currentDensity.value) {
                                currentPadding.value.calculateBottomPadding().toPx()
                            }
                        },
                    )
                }
            val selectionState = rememberSelectionState()
            SideEffect { if (!active) selectionState.clear() }
            val latestRows = rememberUpdatedState(content)
            val latestListState = rememberUpdatedState(listState)
            val latestContentHeader = rememberUpdatedState(contentHeader)
            val latestTitle = rememberUpdatedState(largeTitle)
            val latestHeaderHeight = rememberUpdatedState(headerHeight)
            val latestItemSpacing = rememberUpdatedState(itemSpacing)
            val latestActive = rememberUpdatedState(active)
            val latestUpstream = rememberUpdatedState(upstream)
            val listBody = remember {
                movableContentOf {
                    val hasHeader = latestContentHeader.value != null
                    LazyColumn(
                        state = latestListState.value,
                        modifier = Modifier.fillMaxSize(),
                        flingBehavior = rememberGlasmioFlingBehavior(),
                        contentPadding = currentPadding.value,
                        verticalArrangement = Arrangement.spacedBy(latestItemSpacing.value),
                        userScrollEnabled = latestActive.value,
                        // 独立测量的筛选栏必须与列表一起回弹，交给页面宿主处理。
                        overscrollEffect = if (hasHeader) null else rememberOverscrollEffect(),
                    ) {
                        latestTitle.value?.let { titleContent ->
                            item(key = "github-page-large-title") {
                                DisableSelection { titleContent() }
                            }
                        }
                        if (hasHeader) {
                            item(
                                key = ScrollingContentHeaderKey,
                                contentType = ScrollingContentHeaderKey,
                            ) {
                                Spacer(
                                    Modifier.fillMaxWidth().height(latestHeaderHeight.value),
                                )
                            }
                        }
                        ReadingLazyListScope(this, latestUpstream.value).apply(latestRows.value)
                    }
                }
            }
            CompositionLocalProvider(
                LocalBringIntoViewSpec provides readingSpec,
                LocalMarkdownSelectionHosted provides true,
            ) {
                SelectionContainer(
                    state = selectionState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // 失活时只切换禁选环境，避免重建列表项与滚动状态。
                    if (active) listBody() else DisableSelection { listBody() }
                }
            }
        }
        if (section != null) sections.SaveableStateProvider(section, body)
        else key(listState) { body() }
    }
}
