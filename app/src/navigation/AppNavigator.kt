package moe.yumeyuka.yumehub.navigation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import moe.yumeyuka.yumehub.feature.editor.EditorRoute
import moe.yumeyuka.yumehub.feature.search.ExploreSearchRoute
import moe.yumeyuka.yumehub.ui.navigation.AppPageState
import moe.yumeyuka.yumehub.ui.navigation.AppRoute
import moe.yumeyuka.yumehub.ui.navigation.PageBackHandlers

@Stable
internal class AppNavigationState {
    var locked by mutableStateOf(false)
    val mainListStates = mutableStateMapOf<MainTab, LazyListState>()
}

/** 相同参数可以多次入栈；Navigation 3 的 contentKey 只标识这一次打开。 */
internal class RouteEntry(
    val route: AppRoute,
    val id: String = UUID.randomUUID().toString(),
    private var onEntered: (() -> Unit)? = null,
) {
    var historyTitle: String = ""
    val pageState = AppPageState()
    val backHandlers = PageBackHandlers()
    var entered by mutableStateOf(false)
        private set

    fun markEntered() {
        entered = true
        val callback = onEntered
        onEntered = null
        callback?.invoke()
    }

    fun dispose() {
        if (route is EditorRoute) route.session.dispose()
    }
}

/** 各标签的根条目常驻。只有当前标签能打开详情，切换标签前必须先回到根。 */
@Stable
internal class AppNavigator(private val state: AppNavigationState, restored: RestoredNavigation?) {
    var mainTab by mutableStateOf(restored?.tab ?: MainTab.Home)
        private set

    var tabTransition by mutableStateOf(false)
        private set

    val stacks =
        MainTab.entries.associateWith { tab ->
            mutableStateListOf(RouteEntry(tab.rootRoute(), id = tab.name)).apply {
                if (tab == mainTab && restored != null) addAll(restored.entries)
            }
        }

    val activeStack
        get() = stacks.getValue(mainTab)

    val current: RouteEntry
        get() = activeStack.last()

    // 提交成功后的页面跳转可能早于解锁重组，调用方只需校验条目仍是栈顶。
    fun push(route: AppRoute, onEntered: (() -> Unit)? = null) {
        tabTransition = false
        activeStack.add(RouteEntry(route, onEntered = onEntered))
    }

    fun replaceTop(entry: RouteEntry, route: AppRoute) {
        val stack = activeStack
        if (stack.size > 1 && stack.last() === entry) {
            tabTransition = false
            stack.set(stack.lastIndex, RouteEntry(route)).dispose()
        }
    }

    fun pop() {
        if (state.locked) return
        val stack = activeStack
        if (stack.size > 1) {
            tabTransition = false
            stack.removeAt(stack.lastIndex).dispose()
        } else selectTab(MainTab.Home)
    }

    fun popTo(source: RouteEntry, destination: RouteEntry) {
        if (state.locked || current !== source || source.backHandlers.active) return
        val stack = activeStack
        val index = stack.indexOf(destination)
        if (index < 0 || index >= stack.lastIndex) return
        tabTransition = false
        while (stack.lastIndex > index) stack.removeAt(stack.lastIndex).dispose()
    }

    fun openSearch() {
        if (!state.locked && activeStack.size == 1) push(ExploreSearchRoute)
    }

    fun selectTab(tab: MainTab) {
        if (!state.locked && activeStack.size == 1 && mainTab != tab) {
            tabTransition = true
            mainTab = tab
        }
    }

    fun openMainTab(tab: MainTab) {
        if (state.locked) return
        clearDetails()
        mainTab = tab
    }

    fun clearDetails() {
        val stack = activeStack
        if (stack.size > 1) tabTransition = false
        while (stack.size > 1) stack.removeAt(stack.lastIndex).dispose()
    }
}
