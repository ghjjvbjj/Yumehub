package moe.yumeyuka.yumehub.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderSpec
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBackMenu
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationOperation
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationPhase
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationScaffold
import io.github.neoruaa.glasmio.scaffold.GlasmioPageTitle
import io.github.neoruaa.glasmio.scaffold.LocalGlasmioSidebarExpanded
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavHeaderMotion
import io.github.neoruaa.glasmio.ui.GlasmioTabBarDefaults
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.LocalEditorFocusReady
import moe.yumeyuka.yumehub.ui.navigation.AppBackHandler
import moe.yumeyuka.yumehub.ui.navigation.LocalAppPageState
import moe.yumeyuka.yumehub.ui.navigation.LocalCardMotionEnabled
import moe.yumeyuka.yumehub.ui.navigation.LocalPageBackHandlers
import moe.yumeyuka.yumehub.ui.navigation.LocalPageHeader
import moe.yumeyuka.yumehub.ui.navigation.LocalPageHeaderBottom
import moe.yumeyuka.yumehub.ui.navigation.LocalRouteEntryReady
import moe.yumeyuka.yumehub.ui.navigation.PageHeader
import moe.yumeyuka.yumehub.ui.navigation.RouteDisplay
import moe.yumeyuka.yumehub.ui.navigation.rememberRouteDispatcherOwner

private val retainedKeys = MainTab.entries.mapTo(mutableSetOf<Any>()) { it.name }
private val emptyHeader = GlasmioHeaderSpec(title = "")

private fun navigationOperation(from: Any, to: Any, pop: Boolean) =
    when {
        from in retainedKeys && to in retainedKeys -> GlasmioNavigationOperation.Tab
        pop -> GlasmioNavigationOperation.Pop
        else -> GlasmioNavigationOperation.Push
    }

@Composable
internal fun AppNavContainer(component: AppNavigationComponent, modifier: Modifier = Modifier) {
    val locked = component.state.locked
    // 提交时系统返回由外层消费，页面和 NavDisplay 均不参与预测手势。
    AppBackHandler(enabled = locked) {}
    val dispatcher = rememberRouteDispatcherOwner(enabled = !locked)
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides dispatcher) {
        val navigator = component.navigator
        key(component.navigationSessionId) {
            MainNavigationLayout(navigator, modifier) {
                NavigationDisplay(navigator, locked, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun NavigationDisplay(navigator: AppNavigator, locked: Boolean, modifier: Modifier) {
    val motion =
        remember(navigator) { GlasmioNavHeaderMotion(navigator.current.id, ::navigationOperation) }
    val headers = remember(navigator) { mutableStateMapOf<Any, PageHeader>() }
    val focus = LocalFocusManager.current
    val selected = navigator.mainTab
    val args = LocalNavigationShellArgs.current
    val current = navigator.current
    val atRoot = navigator.activeStack.size == 1
    val topTabs = args.topTabs && atRoot
    DisposableEffect(selected) { onDispose { focus.clearFocus(force = true) } }

    // 所有标签独立装饰，Glasmio 只挂载访问过的根场景并暂停离屏页面。
    var activeEntries = emptyList<NavEntry<RouteEntry>>()
    for (tab in MainTab.entries) {
        val entries =
            key(tab) {
                rememberDecoratedNavEntries(
                    backStack = navigator.stacks.getValue(tab),
                    entryDecorators =
                        listOf(
                            rememberSaveableStateHolderNavEntryDecorator<RouteEntry>(),
                            rememberViewModelStoreNavEntryDecorator<RouteEntry>(),
                        ),
                ) { entry ->
                    NavEntry(key = entry, contentKey = entry.id) {
                        val header = remember(entry) { PageHeader() }
                        DisposableEffect(entry) {
                            headers[entry.id] = header
                            onDispose {
                                if (headers[entry.id] === header) {
                                    entry.historyTitle = header.historyTitle
                                    headers.remove(entry.id)
                                }
                            }
                        }
                        CompositionLocalProvider(LocalPageHeader provides header) {
                            RouteContent(entry, navigator, motion)
                        }
                    }
                }
            }
        if (tab == selected) activeEntries = entries
    }
    val onBack: () -> Unit =
        remember(navigator, current) {
            {
                if (navigator.current === current && !current.backHandlers.active) navigator.pop()
            }
        }
    val backEnabled = !locked && !current.backHandlers.active
    AppBackHandler(enabled = atRoot && selected != MainTab.Home && backEnabled, onBack = onBack)

    val strings = LocalAppStrings.current
    val stack = navigator.activeStack.toList()
    val entries = activeEntries
    GlasmioNavigationBackMenu(
        backStack = stack,
        pageTitle = { entry ->
            entry.route.mainTab()?.title(strings)
                ?: headers[entry.id]?.historyTitle?.takeIf(String::isNotBlank)
                ?: entry.historyTitle.takeIf(String::isNotBlank)
                ?: strings.Common.HistoryPage(stack.indexOf(entry) + 1)
        },
        onBackStackChange = { remaining ->
            remaining.lastOrNull()?.let { navigator.popTo(current, it) }
        },
        backdrop = args.navigationBackdrop,
        backLabel = strings.Common.Back,
    ) { historyAction ->
        GlasmioNavigationScaffold(
            modifier = modifier,
            motion = motion,
            contentBackdrop = args.navigationBackdrop,
            header = { id ->
                val page = headers[id]
                val spec = page?.spec ?: emptyHeader
                if (id == current.id && backEnabled && page?.historyEnabled == true) {
                    remember(current, spec, historyAction) {
                        val history = historyAction(current)
                        spec.copy(
                            leading =
                                spec.leading.map { group ->
                                    if (group.key != "navigation") group
                                    else
                                        group.copy(
                                            actions =
                                                group.actions.map { action ->
                                                    if (action.key != "navigation.back") action
                                                    else
                                                        action.copy(
                                                            menuAnchor = history.menuAnchor,
                                                            onLongClick = history.onLongClick,
                                                        )
                                                },
                                        )
                                },
                        )
                    }
                } else spec
            },
            topBarPreferredWidth =
                if (topTabs)
                    minOf(
                        560.dp,
                        GlasmioTabBarDefaults.preferredWidth(
                            mainNavigationItems(),
                            showsSidebar = true,
                        ),
                    )
                else null,
            topBar = if (topTabs) ({ width -> MainTopTabs(navigator, width) }) else null,
        ) { padding ->
            CompositionLocalProvider(LocalPageHeaderBottom provides padding.calculateTopPadding()) {
                RouteDisplay(
                    entries = entries,
                    motion = motion,
                    retainedKeys = retainedKeys,
                    tabTransition = navigator.tabTransition,
                    backEnabled = backEnabled,
                    onBack = onBack,
                )
            }
        }
    }
}

@Composable
private fun RouteContent(
    entry: RouteEntry,
    navigator: AppNavigator,
    motion: GlasmioNavHeaderMotion,
) {
    // 页面和回调共用同一个栈顶判断，切换账号也会立即撤销旧条目的操作权。
    val component = LocalNavigationShellArgs.current.component
    val top by
        remember(component, entry) { derivedStateOf { component.navigator.current === entry } }
    val isCurrent = remember(component, entry) { { top } }
    val settled by
        remember(entry, motion) {
            derivedStateOf {
                val frame = motion.frame.value
                frame.phase == GlasmioNavigationPhase.Idle && frame.toEntryKey == entry.id
            }
        }
    val active = top && settled
    val tab = entry.route.mainTab()
    LaunchedEffect(entry, active) {
        if (active && !entry.entered) entry.markEntered()
    }
    val dispatcher = rememberRouteDispatcherOwner(enabled = top)
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides dispatcher,
        LocalPageBackHandlers provides entry.backHandlers,
        LocalAppPageState provides entry.pageState,
        LocalRouteEntryReady provides (settled || !top || entry.entered),
        LocalCardMotionEnabled provides active,
        LocalEditorFocusReady provides active,
    ) {
        Box(
            Modifier.fillMaxSize()
                .clipToBounds()
                .background(GlasmioTheme.colors.groupedBackground)
                .then(
                    if (active && tab != null && !component.state.locked)
                        Modifier.mainTabSwipe(navigator, tab)
                    else Modifier,
                )
                .focusProperties { onEnter = { if (!top) cancelFocusChange() } }
                .focusGroup()
                .then(if (top) Modifier else Modifier.clearAndSetSemantics {}),
        ) {
            AppRouteContent(entry, navigator, isCurrent)
            if (
                tab == null ||
                    !LocalNavigationShellArgs.current.topTabs ||
                    LocalGlasmioSidebarExpanded.current
            ) {
                GlasmioPageTitle(entry.id)
            }
        }
    }
}
