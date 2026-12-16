package moe.yumeyuka.yumehub.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.yumeyucca.lucide.Eye
import io.github.yumeyucca.lucide.Lucide
import io.github.yumeyucca.lucide.PanelBottom
import io.github.yumeyucca.lucide.Pencil
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.AnimatedIcon
import moe.yumeyuka.yumehub.ui.component.EditorDock
import moe.yumeyuka.yumehub.ui.component.EditorDockActionSize
import moe.yumeyuka.yumehub.ui.component.EmptyScene
import moe.yumeyuka.yumehub.ui.component.EmptyState
import moe.yumeyuka.yumehub.ui.component.LocalEditorFocusReady
import moe.yumeyuka.yumehub.ui.component.MarkdownEditAction
import moe.yumeyuka.yumehub.ui.component.MarkdownEditorState
import moe.yumeyuka.yumehub.ui.component.MarkdownEditorToolbar
import moe.yumeyuka.yumehub.ui.component.MarkdownPreview
import moe.yumeyuka.yumehub.ui.component.rememberMarkdownSelectionModifier
import moe.yumeyuka.yumehub.ui.component.text.GlasmioEditableText
import moe.yumeyuka.yumehub.ui.navigation.EditorFileReadStatus
import moe.yumeyuka.yumehub.ui.navigation.EditorSession
import moe.yumeyuka.yumehub.ui.navigation.LocalAppPageHost
import moe.yumeyuka.yumehub.ui.navigation.LocalEditorBackdropSource
import moe.yumeyuka.yumehub.ui.navigation.LocalEditorContentInsets
import moe.yumeyuka.yumehub.ui.theme.EditorFontFamily

@Composable
internal fun EditorMarkdownContent(
    session: EditorSession,
    state: MarkdownEditorState,
    fileReadStatus: EditorFileReadStatus?,
    modifier: Modifier = Modifier,
) {
    val colors = GlasmioTheme.colors
    val host = requireNotNull(LocalAppPageHost.current)
    val contentInsets = LocalEditorContentInsets.current
    val editorContentHorizontalPadding = 16.dp
    val commonStrings = LocalAppStrings.current.Common
    val markdownStrings = LocalAppStrings.current.Markdown
    var preview by
        rememberSaveable(session.id, session.pageUrl) { mutableStateOf(session.previewOnOpen) }
    var live by remember(session, session.pageUrl, session.editable) { mutableStateOf(false) }
    var confirmLive by
        remember(session, session.pageUrl, session.editable) { mutableStateOf(false) }
    var liveText by remember(session, session.pageUrl) { mutableStateOf("") }
    val split =
        live && session.editable && !preview && fileReadStatus == null && !session.closeRequested
    LaunchedEffect(split, session.source) {
        if (split) {
            delay(800)
            liveText = session.source
        }
    }
    if (confirmLive) {
        AlertDialog(
            onDismissRequest = { confirmLive = false },
            title = { Text(markdownStrings.LivePreview) },
            text = { Text(markdownStrings.LiveNotice) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLive = false
                        liveText = session.source
                        preview = false
                        live = true
                    },
                ) {
                    Text(commonStrings.Confirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLive = false }) { Text(commonStrings.Cancel) }
            },
        )
    }
    var previousEditable by remember(session) { mutableStateOf(session.editable) }
    val focusRequester = remember(session) { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusReady = LocalEditorFocusReady.current
    var editorPlaced by remember(session) { mutableStateOf(false) }
    var editorFocused by remember(session) { mutableStateOf(false) }
    val fileReady = fileReadStatus == null
    val enabled = fileReady && session.editable && !session.submitting && !session.closeRequested
    val selectionMenu =
        rememberMarkdownSelectionModifier(state, enabled && !preview, session::changeSource)
    LaunchedEffect(session, session.editable) {
        if (!previousEditable && session.editable && preview) {
            preview = false
        }
        previousEditable = session.editable
    }
    LaunchedEffect(session, enabled, preview, focusReady, editorPlaced) {
        if (!preview && enabled && focusReady && editorPlaced) {
            focusRequester.requestFocus()
            snapshotFlow { editorFocused }.first { it }
            keyboard?.show()
        }
    }
    val applyFormatting: (MarkdownEditAction) -> Unit =
        remember(enabled, preview, state, session) {
            { action ->
                if (enabled && !preview) {
                    state.apply(action)
                    session.changeSource(state.value.text)
                }
            }
        }
    val onOpenPreviewLink: (String) -> Boolean =
        remember(host, session) {
            { url -> !host.navigationEnabled || session.openMarkdownLink(url, host.onOpenEditor) }
        }
    val baseBodyStyle = GlasmioTheme.textStyles.body
    val editorTextStyle =
        remember(baseBodyStyle, colors.content) {
            baseBodyStyle.copy(
                color = colors.content,
                fontFamily = EditorFontFamily,
                fontSize = 16.sp,
                lineHeight = 24.sp,
            )
        }

    val dockBackdrop = rememberLayerBackdrop()
    val imeInsets = WindowInsets.ime
    val navigationInsets = WindowInsets.navigationBars
    val dockHeight = EditorDockActionSize
    // 外层统一消费键盘和导航栏 inset；间距不随可见性切换，避免收起末段跳变。
    val dockBottomPadding = 12.dp
    val dockClearance = dockHeight + dockBottomPadding + 16.dp
    val topInsetPadding = contentInsets.calculateTopPadding()
    val sharedContentPadding =
        remember(topInsetPadding, dockClearance) {
            PaddingValues(
                start = editorContentHorizontalPadding,
                end = editorContentHorizontalPadding,
                top = topInsetPadding + 16.dp,
                bottom = dockClearance,
            )
        }
    Box(modifier) {
        // 顶栏与底栏仅采样原生编辑器和背景；预览正文是两个采样层之外的兄弟节点。
        EditorFileReadContent(
            status = fileReadStatus,
            showEditor = !preview,
            modifier =
                (if (split) Modifier.fillMaxWidth().fillMaxHeight(.5f)
                    else Modifier.matchParentSize())
                    .then(LocalEditorBackdropSource.current)
                    .glassBackdropSource(dockBackdrop)
                    .trackBackdropPosition(dockBackdrop)
                    .background(colors.elevatedBackground),
        ) {
            DisposableEffect(focusRequester) {
                onDispose { editorPlaced = false }
            }
            GlasmioEditableText(
                value = state.value,
                onValueChange = {
                    if (enabled && !preview) {
                        state.edit(it)
                        session.changeSource(state.value.text)
                    }
                },
                modifier =
                    Modifier.fillMaxSize()
                        .focusRequester(focusRequester)
                        .onGloballyPositioned { editorPlaced = true }
                        .onFocusChanged { editorFocused = it.isFocused }
                        .then(selectionMenu),
                enabled = !session.submitting,
                readOnly = !session.editable || session.closeRequested || preview,
                textStyle = editorTextStyle,
                singleLine = false,
                maxLines = Int.MAX_VALUE,
                topViewportInset = topInsetPadding,
                bottomViewportInset = if (split) 0.dp else dockClearance,
                contentPadding =
                    if (split)
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = topInsetPadding + 16.dp,
                            bottom = 8.dp,
                        )
                    else sharedContentPadding,
            )
        }
        if (fileReady) {
            val source = if (split) liveText else session.source
            val html = if (split) null else session.readHtml
            val empty = remember(source, html) { source.isBlank() && html.isNullOrBlank() }
            val previewVisible = (preview || split) && !empty
            val pageUrl = session.pageUrl
            key(pageUrl) {
                // MarkdownPreview mounts only on first display, then stays behind the editor.
                MarkdownPreview(
                    text = source,
                    html = html,
                    visible = previewVisible,
                    modifier =
                        if (split && previewVisible)
                            Modifier.align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(.5f)
                                .zIndex(1f)
                                .padding(top = 1.dp)
                        else
                            Modifier.matchParentSize()
                                .zIndex(if (previewVisible) 1f else -1f)
                                .layout { measurable, constraints ->
                                    // 外层按键盘逐帧收缩；预览按无键盘高度固定测量，避免收起键盘时逐帧
                                    // resize 预览正文产生空白帧。超出部分位于键盘区域之下。
                                    val keyboardHeight =
                                        (imeInsets.getBottom(this) -
                                                navigationInsets.getBottom(this))
                                            .coerceAtLeast(0)
                                    val height = constraints.maxHeight + keyboardHeight
                                    val placeable =
                                        measurable.measure(
                                            constraints.copy(
                                                minHeight = height,
                                                maxHeight = height,
                                            ),
                                        )
                                    layout(constraints.maxWidth, constraints.maxHeight) {
                                        placeable.place(0, 0)
                                    }
                                },
                    pageUrl = pageUrl,
                    repositoryRootUrl = session.repositoryRootUrl,
                    scrollToAnchor = session.scrollToAnchor,
                    onOpenLink = onOpenPreviewLink,
                    contentPadding =
                        if (split)
                            PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = dockClearance,
                            )
                        else sharedContentPadding,
                )
            }
            if (preview && empty) {
                EmptyState(
                    scene = EmptyScene.Inbox,
                    title = LocalAppStrings.current.Repository.ContentEmpty,
                    modifier = Modifier.padding(top = contentInsets.calculateTopPadding()),
                )
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides dockBackdrop) {
            Row(
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .zIndex(2f)
                        .fillMaxWidth()
                        .padding(
                            start = editorContentHorizontalPadding,
                            end = editorContentHorizontalPadding,
                            bottom = dockBottomPadding,
                        ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditorDock(height = dockHeight) {
                    GlasmioIconButton(
                        onClick = {
                            live = false
                            val nextPreview = !preview
                            if (nextPreview && editorFocused) {
                                // 先释放输入焦点，再组合预览正文，避免 IME/选区同帧跳变。
                                focusManager.clearFocus(force = true)
                                keyboard?.hide()
                            }
                            preview = nextPreview
                        },
                        enabled = fileReady && !session.submitting && !session.closeRequested,
                        navigationSurfaceColor =
                            if (GlasmioTheme.appearance.reduceTransparency) colors.container
                            else Color.Transparent,
                        sampleBackdrop = false,
                        size = dockHeight,
                    ) {
                        AnimatedIcon(
                            imageVector = if (preview) Lucide.Pencil else Lucide.Eye,
                            contentDescription =
                                when {
                                    !preview -> markdownStrings.Preview
                                    session.editable -> commonStrings.Edit
                                    else -> markdownStrings.ViewSource
                                },
                            size = 20.dp,
                            tint = colors.content,
                        )
                    }
                }
                if (session.editable)
                    EditorDock(height = dockHeight) {
                        GlasmioIconButton(
                            onClick = { if (split) live = false else confirmLive = true },
                            enabled = enabled,
                            sampleBackdrop = false,
                            size = dockHeight,
                            navigationSurfaceColor =
                                if (split) colors.container else Color.Transparent,
                        ) {
                            AnimatedIcon(
                                imageVector = Lucide.PanelBottom,
                                contentDescription =
                                    if (split) markdownStrings.ExitLive
                                    else markdownStrings.LivePreview,
                                size = 20.dp,
                                tint = colors.content,
                            )
                        }
                    }
                EditorDock(modifier = Modifier.weight(1f), height = dockHeight) {
                    MarkdownEditorToolbar(
                        hasSelection = !state.value.selection.collapsed,
                        enabled = enabled && !preview,
                        onAction = applyFormatting,
                        modifier = Modifier.fillMaxHeight(),
                        actionSize = dockHeight,
                    )
                }
            }
        }
    }
}
