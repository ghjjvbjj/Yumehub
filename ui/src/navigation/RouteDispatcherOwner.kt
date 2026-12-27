package moe.yumeyuka.yumehub.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

internal class RouteDispatcherOwner(parent: NavigationEventDispatcherOwner) :
    NavigationEventDispatcherOwner, RememberObserver {
    override val navigationEventDispatcher =
        NavigationEventDispatcher(parent.navigationEventDispatcher)

    // 切号时外壳可能先于 Pager 的子组合释放。AndroidX 会递归销毁所有子分发器。
    private val parentOwner = parent as? RouteDispatcherOwner
    private var disposed = false
    private val active: Boolean
        get() = !disposed && parentOwner?.active != false

    fun update(enabled: Boolean) {
        if (active) navigationEventDispatcher.isEnabled = enabled
    }

    override fun onRemembered() = Unit

    override fun onAbandoned() = onForgotten()

    override fun onForgotten() {
        if (!active) return
        disposed = true
        navigationEventDispatcher.dispose()
    }
}

@Composable
fun rememberRouteDispatcherOwner(enabled: Boolean): NavigationEventDispatcherOwner {
    val parent = checkNotNull(LocalNavigationEventDispatcherOwner.current)
    val owner = remember(parent) { RouteDispatcherOwner(parent) }
    SideEffect { owner.update(enabled) }
    return owner
}
