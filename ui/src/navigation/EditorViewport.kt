package moe.yumeyuka.yumehub.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.progressiveBlurBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.scaffold.GlasmioScaffold

/** 传给编辑器内部的 contentPadding，使首行避开顶栏且仍可随正文滚入模糊区。 */
val LocalEditorContentInsets = compositionLocalOf<PaddingValues> { PaddingValues(0.dp) }

/** 固定错误提示使用顶栏下沿，不使用正文为模糊尾部预留的额外距离。 */
val LocalEditorHeaderHeight = compositionLocalOf { 0.dp }

/** 录制不透明背景和原生正文；加载交接时不换录制节点，预览正文和玻璃控件留在层外。 */
val LocalEditorBackdropSource = compositionLocalOf<Modifier> { Modifier }

/** 正文占满视口，顶栏叠在独立采样层之上；底部系统栏和键盘 inset 仅在此消费。 */
@Composable
internal fun EditorViewport(
    title: String,
    navigation: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
    titleContent: (@Composable () -> Unit)?,
) {
    val backdrop = rememberLayerBackdrop()
    val blur = GlasmioTheme.appearance.usesBackdrop
    val colors = GlasmioTheme.colors
    val reservedActionWidth = with(LocalDensity.current) { 104.dp.roundToPx() }
    var navigationWidth by remember { mutableIntStateOf(reservedActionWidth) }
    var actionsWidth by remember { mutableIntStateOf(reservedActionWidth) }
    val titleSidePadding =
        with(LocalDensity.current) { maxOf(navigationWidth, actionsWidth).toDp() } + 24.dp

    // 键盘和导航栏在布局阶段统一消费，收起末段也不能低于导航栏的安全边界。
    GlasmioScaffold(
        modifier =
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = colors.elevatedBackground,
        topBar = {
            CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
                PageTopBar(
                    title = title,
                    solidBackground = if (blur) null else colors.elevatedBackground,
                    navigation = {
                        Box(
                            Modifier.onSizeChanged {
                                navigationWidth = maxOf(reservedActionWidth, it.width)
                            },
                        ) {
                            navigation()
                        }
                    },
                    actions = {
                        Row(
                            Modifier.onSizeChanged {
                                actionsWidth = maxOf(reservedActionWidth, it.width)
                            },
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            actions()
                        }
                    },
                    titleContent =
                        titleContent?.let {
                            {
                                Box(
                                    Modifier.fillMaxWidth().padding(horizontal = titleSidePadding),
                                ) {
                                    it()
                                }
                            }
                        },
                )
            }
        },
    ) { padding ->
        val headerHeight = padding.calculateTopPadding()
        val contentInsets = PaddingValues(top = headerHeight + if (blur) 34.dp else 0.dp)
        CompositionLocalProvider(
            LocalEditorContentInsets provides contentInsets,
            LocalEditorHeaderHeight provides headerHeight,
            LocalGlassBackdrop provides backdrop,
            // 背景也必须录入采样层，避免代码页仅录到透明底文字而使玻璃取色异常。
            LocalEditorBackdropSource provides
                (if (GlasmioTheme.appearance.usesBackdrop)
                        Modifier.layerBackdrop(backdrop, reuseContent = true)
                            .trackBackdropPosition(backdrop)
                    else Modifier)
                    .background(colors.elevatedBackground),
        ) {
            content()
        }
        if (blur) {
            Box(
                Modifier.fillMaxWidth()
                    .height(contentInsets.calculateTopPadding())
                    .progressiveBlurBackdrop(backdrop, progress = 1f),
            )
        }
    }
}
