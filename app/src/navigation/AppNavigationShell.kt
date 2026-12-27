package moe.yumeyuka.yumehub.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.rememberSharedGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioAdaptiveNavigationDefaults
import io.github.neoruaa.glasmio.scaffold.GlasmioAdaptiveNavigationScaffold
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBarWithTrailingItem
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationLayout
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationBarStyle
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationLayout
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationScrollHint
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioAdaptiveNavigationState
import io.github.neoruaa.glasmio.ui.CompactBottomControlSize
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBarStyle
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import kotlinx.coroutines.flow.StateFlow
import moe.yumeyuka.yumehub.data.storage.mmkv.AccountAvatar
import moe.yumeyuka.yumehub.feature.profile.SettingsViewModel
import moe.yumeyuka.yumehub.locale.AppStrings
import moe.yumeyuka.yumehub.locale.LocalAppStrings

internal sealed interface NavigationItem

internal data object SearchItem : NavigationItem

internal enum class MainTab(val symbol: SfSymbol) : NavigationItem {
    Home(SfSymbol.House),
    Notifications(SfSymbol.RadioWaves),
    Explore(SfSymbol.Safari),
    Profile(SfSymbol.PersonFilled);

    fun title(strings: AppStrings): String =
        when (this) {
            Home -> strings.Home.Title
            Notifications -> strings.Notifications.Title
            Explore -> strings.Explore.Title
            Profile -> strings.Profile.Title
        }
}

private val BottomBarContentGap = 8.dp

/** 列表在悬浮栏上方另留 8dp 间距，AppListPage 再加统一的 24dp 页尾留白。 */
internal fun mainBottomBarClearance(style: GlasmioNavigationBarStyle): Dp =
    style.surfaceHeight + BottomBarContentGap

/**
 * 已登录外壳：只负责脚手架、玻璃采样源和路由环境。
 *
 * 底栏由导航外壳持有，翻页时不替换指示器。
 */
@Composable
internal fun AppNavigationShell(
    navigationComponent: AppNavigationComponent,
    currentLogin: String,
    accounts: StateFlow<List<AccountAvatar>>,
    onAddAccount: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onSignOut: () -> Unit,
    settingsViewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val keepBottomBarExpanded by
        settingsViewModel.keepBottomBarExpanded.collectAsStateWithLifecycle()
    // 只录制导航实际放置的内容。顶栏、底栏和跨窗口弹层共享同一画面，不录入导航栏自身。
    val navigationBackdrop = rememberLayerBackdrop()
    val glassBase = rememberCanvasBackdrop(LocalGlassColors.current.groupedBackground)
    val sharedBackdrop = rememberSharedGlassBackdrop(glassBase, navigationBackdrop)
    val adaptiveNavigation = rememberGlasmioAdaptiveNavigationState()
    val navigationLayout = glasmioNavigationLayout()
    val topTabs = navigationLayout == GlasmioNavigationLayout.TopTabs
    val bottomBarStyle = glasmioNavigationBarStyle()
    val navigationBars = WindowInsets.navigationBars
    val navigationInset = navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomBarSafeArea = navigationBars.union(WindowInsets.displayCutout)
    val bottomBarInset =
        bottomBarSafeArea
            .asPaddingValues()
            .calculateBottomPadding()
            .coerceAtLeast(GlasmioAdaptiveNavigationDefaults.PortraitLayoutSideMargin)
    val pageReports =
        remember(navigationComponent) { PageInteractionLocks(navigationComponent.state) }
    val latestOnSignOut by rememberUpdatedState(onSignOut)
    val signOut: () -> Unit = remember { { latestOnSignOut() } }
    // 只在真正会变的入参变化时换对象；路由内容经 CompositionLocal 读取，谁读到变化谁重组。
    val shellArgs =
        remember(
            navigationComponent,
            pageReports,
            adaptiveNavigation,
            topTabs,
            bottomBarStyle,
            navigationInset,
            bottomBarInset,
            currentLogin,
            accounts,
            onAddAccount,
            onSwitchAccount,
            keepBottomBarExpanded,
            navigationBackdrop,
        ) {
            NavigationShellArgs(
                component = navigationComponent,
                pageReports = pageReports,
                adaptiveNavigation = adaptiveNavigation,
                topTabs = topTabs,
                bottomBarStyle = bottomBarStyle,
                navigationInset = navigationInset,
                bottomBarInset = bottomBarInset,
                currentLogin = currentLogin,
                accounts = accounts,
                onAddAccount = onAddAccount,
                onSwitchAccount = onSwitchAccount,
                keepBottomBarExpanded = keepBottomBarExpanded,
                navigationBackdrop = navigationBackdrop,
                onSignOut = signOut,
            )
        }

    GlasmioAdaptiveNavigationScaffold(
        state = adaptiveNavigation,
        layout = navigationLayout,
        sidebarEnabled = topTabs && navigationComponent.navigator.activeStack.size == 1,
        extendContentUnderSidebar = true,
        contentBackdrop = navigationBackdrop,
        modifier = modifier,
        sidebar = { MainSidebar(navigationComponent.navigator, adaptiveNavigation) },
    ) {
        CompositionLocalProvider(
            LocalGlassBackdrop provides glassBase,
            LocalBlurBackdrop provides sharedBackdrop,
            LocalNavigationShellArgs provides shellArgs,
        ) {
            AppNavContainer(
                component = navigationComponent,
                modifier = Modifier.fillMaxSize().clipToBounds(),
            )
        }
    }
}

@Composable
internal fun mainNavigationItems(): List<GlasmioTabItem<NavigationItem>> {
    val strings = LocalAppStrings.current
    return remember(strings) {
        MainTab.entries.map { GlasmioTabItem<NavigationItem>(it, it.title(strings), it.symbol) }
    }
}

@Composable
internal fun MainBottomBar(
    selectedTab: MainTab,
    onSelected: (NavigationItem) -> Unit,
    backdrop: Backdrop,
    compactProgress: State<Float>,
    scrollHintProgress: State<Float>,
    onExpand: () -> Unit,
    style: GlasmioNavigationBarStyle,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val mainTabItems = mainNavigationItems()
    val searchItem =
        remember(strings) {
            GlasmioTabItem<NavigationItem>(SearchItem, strings.Common.Search, SfSymbol.Search)
        }
    val horizontalMargin =
        if (style == GlasmioNavigationBarStyle.Horizontal)
            GlasmioAdaptiveNavigationDefaults.HorizontalLayoutSideMargin
        else GlasmioAdaptiveNavigationDefaults.PortraitLayoutSideMargin
    Box(modifier) {
        GlasmioBackdropProvider(backdrop) {
            GlasmioNavigationBarWithTrailingItem(
                items = mainTabItems,
                trailingItem = searchItem,
                detachTrailingItem = true,
                selectedKey = selectedTab,
                onSelected = onSelected,
                onExpand = onExpand,
                compactProgress = compactProgress,
                style = style,
                onReselect = onSelected,
                compactSize = CompactBottomControlSize,
                backdrop = backdrop,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = horizontalMargin)
                        .glasmioNavigationScrollHint(scrollHintProgress)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing
                                .only(WindowInsetsSides.Horizontal)
                                .union(WindowInsets(bottom = bottomInset)),
                        ),
            )
        }
    }
}
