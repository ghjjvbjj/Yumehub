package moe.yumeyuka.yumehub.ui.navigation

import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteDispatcherOwnerTest {
    private val activity =
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }

    @Test
    fun accountSwitchMayDisposeTheShellBeforeItsPagerPages() {
        val shell = RouteDispatcherOwner(activity)
        val page = RouteDispatcherOwner(shell)
        val next = RouteDispatcherOwner(activity)
        shell.onForgotten()
        page.update(false)
        page.onForgotten()
        next.update(false)
        assertFalse(next.navigationEventDispatcher.isEnabled)
        next.update(true)
        assertTrue(next.navigationEventDispatcher.isEnabled)
        next.onForgotten()
    }

    @Test
    fun removingAPageLeavesItsParentUsable() {
        val shell = RouteDispatcherOwner(activity)
        val page = RouteDispatcherOwner(shell)
        page.onAbandoned()
        shell.update(true)
        assertTrue(shell.navigationEventDispatcher.isEnabled)
        shell.onForgotten()
    }
}
