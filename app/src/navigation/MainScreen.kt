package moe.yumeyuka.yumehub.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioAdaptiveNavigationState
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioNavigationScrollState
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSidebarRow
import io.github.neoruaa.glasmio.ui.GlasmioSidebarToggleIcon
import io.github.neoruaa.glasmio.ui.GlasmioSidebarToolbar
import io.github.neoruaa.glasmio.ui.GlasmioTabBar
import kotlin.math.abs
import moe.yumeyuka.yumehub.R
import moe.yumeyuka.yumehub.locale.LocalAppStrings

private fun AppNavigator.selectItem(item: NavigationItem) {
    when (item) {
        is MainTab -> selectTab(item)
        SearchItem -> openSearch()
    }
}

@Composable
internal fun MainTopTabs(navigator: AppNavigator, availableWidth: Dp) {
    val state = LocalNavigationShellArgs.current.adaptiveNavigation
    val strings = LocalAppStrings.current.Common
    DisposableEffect(state) { onDispose { state.tabBarBounds.value = null } }
    GlasmioTabBar(
        items = mainNavigationItems(),
        selectedKey = navigator.mainTab,
        onSelected = navigator::selectItem,
        onReselect = navigator::selectItem,
        searchKey = SearchItem,
        searchLabel = strings.Search,
        onSearchClick = navigator::openSearch,
        onSidebarToggle = state::toggleSidebar,
        sidebarToggleLabel =
            if (state.sidebarExpanded) strings.HideSidebar else strings.ShowSidebar,
        modifier =
            Modifier.widthIn(max = minOf(560.dp, availableWidth)).onGloballyPositioned {
                state.tabBarBounds.value = it.boundsInWindow()
            },
    )
}

@Composable
internal fun MainSidebar(navigator: AppNavigator, state: GlasmioAdaptiveNavigationState) {
    val strings = LocalAppStrings.current
    Column(
        Modifier.fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
    ) {
        GlasmioSidebarToolbar(
            leading = {
                Text(
                    stringResource(R.string.app_name),
                    Modifier.padding(horizontal = 10.dp),
                    style = IosTypography.headline,
                )
            },
            trailing = {
                GlasmioIconButton(
                    onClick = { state.sidebarExpanded = false },
                    modifier =
                        Modifier.semantics { contentDescription = strings.Common.HideSidebar },
                ) {
                    GlasmioSidebarToggleIcon()
                }
            },
        )
        Column(Modifier.verticalScroll(rememberScrollState())) {
            GlasmioSidebarRow(
                title = strings.Common.Search,
                symbol = SfSymbol.Search,
                onClick = navigator::openSearch,
            )
            MainTab.entries.forEach { tab ->
                GlasmioSidebarRow(
                    title = tab.title(strings),
                    symbol = tab.symbol,
                    selected = tab == navigator.mainTab,
                    onClick = { navigator.selectTab(tab) },
                )
            }
        }
    }
}

// 根页面仍支持横滑。子列表先消费横向拖动，详情页完全交给 Glasmio 处理。
@Composable
internal fun Modifier.mainTabSwipe(navigator: AppNavigator, tab: MainTab): Modifier {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    return pointerInput(navigator, tab, direction) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onHorizontalDrag = { _, delta -> distance += delta },
            onDragEnd = {
                if (
                    abs(distance) >= minOf(size.width * .2f, 72.dp.toPx()) &&
                        navigator.mainTab == tab
                ) {
                    val step = if (distance < 0f) direction else -direction
                    MainTab.entries.getOrNull(tab.ordinal + step)?.let(navigator::selectTab)
                }
            },
        )
    }
}

/** 所有根页共用底栏和滚动指示器。 */
@Composable
internal fun MainNavigationLayout(
    navigator: AppNavigator,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val args = LocalNavigationShellArgs.current
    val selectedTab = navigator.mainTab
    val showBottomBar = !args.topTabs && navigator.activeStack.size == 1
    val scrollEnabled = showBottomBar && !args.keepBottomBarExpanded
    val navigationScrollState =
        rememberGlasmioNavigationScrollState(
            scrollState = args.component.state.mainListStates[selectedTab],
            enabled = scrollEnabled,
        )
    val onSelected = remember(navigator) { navigator::selectItem }
    val onExpand = remember(navigationScrollState) { navigationScrollState::expand }
    val expandedProgress = remember { mutableFloatStateOf(0f) }
    val scrollModifier =
        if (scrollEnabled) Modifier.nestedScroll(navigationScrollState.nestedScrollConnection)
        else Modifier

    Box(modifier) {
        Box(Modifier.fillMaxSize().then(scrollModifier)) { content() }
        AnimatedVisibility(
            visible = showBottomBar,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            MainBottomBar(
                selectedTab = selectedTab,
                onSelected = onSelected,
                backdrop = LocalBlurBackdrop.current,
                style = args.bottomBarStyle,
                bottomInset = args.bottomBarInset,
                compactProgress =
                    if (args.keepBottomBarExpanded) expandedProgress
                    else navigationScrollState.compactProgress,
                scrollHintProgress =
                    if (args.keepBottomBarExpanded) expandedProgress
                    else navigationScrollState.scrollHintProgress,
                onExpand = onExpand,
            )
        }
    }
}
