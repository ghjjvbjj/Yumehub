package moe.yumeyuka.yumehub.ui.navigation

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationOperation
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationPhase
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationScaffold
import io.github.neoruaa.glasmio.scaffold.GlasmioPageTitle
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavHeaderMotion
import moe.yumeyuka.yumehub.ui.theme.YumehubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppPageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun host(reduceTransparency: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            YumehubTheme(reduceTransparency = reduceTransparency) {
                val host = remember { AppPageHost(0.dp, false, {}, {}) }
                CompositionLocalProvider(LocalAppPageHost provides host) {
                    GlasmioBackdropProvider(
                        rememberCanvasBackdrop(GlasmioTheme.colors.groupedBackground),
                        content,
                    )
                }
            }
        }
    }

    @Test
    fun predictiveBackTracksCancelsAndCommitsOnce() {
        val stack = mutableStateListOf("Home", "Detail")
        val motion = GlasmioNavHeaderMotion(stack.last())
        val dispatcher = compose.activity.onBackPressedDispatcher
        var intercepted by mutableStateOf(true)
        host {
            val entries =
                rememberDecoratedNavEntries(backStack = stack) { id ->
                    NavEntry(id, contentKey = id) {
                        if (id == "Detail")
                            AppBackHandler(enabled = intercepted) { intercepted = false }
                        Box(Modifier.fillMaxSize().testTag(id))
                    }
                }
            RouteDisplay(
                entries = entries,
                motion = motion,
                retainedKeys = setOf("Home"),
                tabTransition = false,
                backEnabled = !intercepted,
                onBack = { stack.removeAt(stack.lastIndex) },
            )
        }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle {
            assertTrue(!intercepted)
            assertEquals(2, stack.size)
        }
        val detail = compose.onNodeWithTag("Detail")
        val start = detail.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        try {
            for (cancel in listOf(true, false)) {
                compose.runOnUiThread {
                    dispatcher.dispatchOnBackStarted(
                        BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT),
                    )
                    dispatcher.dispatchOnBackProgressed(
                        BackEventCompat(300f, 100f, .5f, BackEventCompat.EDGE_LEFT),
                    )
                }
                compose.mainClock.advanceTimeBy(300)
                val offset = detail.fetchSemanticsNode().boundsInRoot.left - start.left
                assertEquals(.5f, offset / start.width, .03f)
                compose.runOnUiThread {
                    assertEquals(GlasmioNavigationPhase.Tracking, motion.frame.value.phase)
                    if (cancel) dispatcher.dispatchOnBackCancelled() else dispatcher.onBackPressed()
                }
                compose.mainClock.advanceTimeBy(1500)
                if (cancel) {
                    assertEquals(start, detail.fetchSemanticsNode().boundsInRoot)
                    assertEquals(2, stack.size)
                }
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        detail.assertDoesNotExist()
        compose.onNodeWithTag("Home").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf("Home"), stack.toList())
            assertEquals(GlasmioNavigationPhase.Idle, motion.frame.value.phase)
        }
    }

    @Test
    fun tabSwitchDoesNotRecreateVisitedPagesOrMountSkippedTabs() {
        val keys = listOf("Home", "Inbox", "Explore", "Profile")
        val stacks = keys.map { mutableStateListOf(it) }
        var selected by mutableStateOf(0)
        val mounts = mutableListOf<String>()
        val motion =
            GlasmioNavHeaderMotion(keys.first()) { _, _, _ -> GlasmioNavigationOperation.Tab }
        host {
            val tabs = stacks.map { stack ->
                rememberDecoratedNavEntries(backStack = stack) { id ->
                    NavEntry(id, contentKey = id) {
                        DisposableEffect(id) {
                            mounts.add(id)
                            onDispose {}
                        }
                        Text(id)
                    }
                }
            }
            RouteDisplay(
                entries = tabs[selected],
                motion = motion,
                retainedKeys = keys.toSet(),
                tabTransition = true,
                backEnabled = false,
                onBack = {},
            )
        }
        for (index in listOf(0, 3, 0, 3)) {
            compose.runOnIdle { selected = index }
            compose.onNodeWithText(keys[index]).assertIsDisplayed()
        }
        compose.runOnIdle {
            assertEquals(listOf("Home", "Profile"), mounts)
            assertEquals("Profile", motion.committedKey)
        }
    }

    @Test
    fun switchingAccountsReplacesThePagerAndItsBackHandlers() {
        var account by mutableStateOf("A")
        val backEvents = mutableListOf<String>()
        val activity = compose.activity
        host {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides activity) {
                val login = account
                key(login) {
                    val shell = rememberRouteDispatcherOwner(enabled = true)
                    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides shell) {
                        HorizontalPager(
                            state = rememberPagerState { 2 },
                            beyondViewportPageCount = 1,
                        ) { index ->
                            val page = rememberRouteDispatcherOwner(enabled = index == 0)
                            CompositionLocalProvider(
                                LocalNavigationEventDispatcherOwner provides page,
                            ) {
                                AppBackHandler { backEvents += "$login-$index" }
                                Text("$login-$index")
                            }
                        }
                    }
                }
            }
        }
        for (login in listOf("A", "B", "A")) {
            compose.runOnIdle { account = login }
            compose.onNodeWithText("$login-0").assertIsDisplayed()
            compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        }
        compose.runOnIdle { assertEquals(listOf("A-0", "B-0", "A-0"), backEvents) }
    }

    @Test
    fun shortHomeListCanCollapseAndRestoreItsTitle() {
        val header = PageHeader()
        val state = LazyListState()
        host {
            GlasmioNavigationScaffold(
                motion = remember { GlasmioNavHeaderMotion("MainTabs") },
                header = { header.spec },
            ) { padding ->
                CompositionLocalProvider(
                    LocalPageHeaderBottom provides padding.calculateTopPadding(),
                    LocalPageHeader provides header,
                ) {
                    AppPage(
                        title = "Home",
                        smallTitle = "Compact",
                        back = false,
                        listState = state,
                    ) {
                        item { Text("My work", Modifier.height(48.dp)) }
                    }
                    GlasmioPageTitle("MainTabs")
                }
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        compose.runOnIdle { assertTrue(state.canScrollForward) }
        list.performScrollToIndex(1)
        compose.onNodeWithText("Compact").assertIsDisplayed()
        compose.runOnIdle {
            val scroll = requireNotNull(header.spec.scrollState)
            assertEquals(1f, scroll.collapseProgress(), 0.01f)
            assertEquals(1f, scroll.scrollEdgeProgress(), 0.01f)
        }
        list.performScrollToIndex(0)
        compose.runOnIdle {
            val scroll = requireNotNull(header.spec.scrollState)
            assertEquals(0f, scroll.collapseProgress(), 0.01f)
            assertEquals(0f, scroll.scrollEdgeProgress(), 0.01f)
        }
    }

    @Test
    fun sharedTitleFollowsTheSelectedListAndPreservesHeaderOrder() {
        val header = PageHeader()
        val first = LazyListState()
        val second = LazyListState()
        var selected by mutableStateOf(first)
        var opened = false
        host {
            GlasmioNavigationScaffold(
                motion = remember { GlasmioNavHeaderMotion("page") },
                header = { header.spec },
            ) { padding ->
                CompositionLocalProvider(
                    LocalPageHeaderBottom provides padding.calculateTopPadding(),
                    LocalPageHeader provides header,
                ) {
                    AppPage(
                        title = "Repository",
                        smallTitle = "Compact",
                        back = false,
                        titleOnClick = { opened = true },
                        listState = selected,
                        contentHeader = { Text("Filters") },
                    ) {
                        items(50) { Text("Row $it", Modifier.height(60.dp)) }
                    }
                    GlasmioPageTitle("page")
                }
            }
        }
        val title = compose.onNodeWithText("Repository")
        val filters = compose.onNodeWithText("Filters")
        title.performClick()
        compose.runOnIdle { assertTrue(opened) }
        assertTrue(
            title.getUnclippedBoundsInRoot().bottom <= filters.getUnclippedBoundsInRoot().top,
        )
        assertTrue(
            filters.getUnclippedBoundsInRoot().bottom <=
                compose.onNodeWithText("Row 0").getUnclippedBoundsInRoot().top,
        )
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(10)
        compose.onNodeWithText("Compact").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1f, header.spec.scrollState!!.collapseProgress(), 0.01f)
            selected = second
        }
        title.assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0f, header.spec.scrollState!!.collapseProgress(), 0.01f)
            selected = first
        }
        compose.onNodeWithText("Row 8").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1f, header.spec.scrollState!!.collapseProgress(), 0.01f) }
    }

    @Test
    fun editorUsesOnlyItsCustomTitleAndKeepsFirstLineBelowIt() {
        host(reduceTransparency = true) {
            AppPage(
                title = "Fallback",
                back = false,
                editorTitle = { Text("file.kt") },
                editorContent = {
                    Box(
                        Modifier.fillMaxSize()
                            .then(LocalEditorBackdropSource.current)
                            .padding(LocalEditorContentInsets.current),
                    ) {
                        Text("First line")
                    }
                },
            )
        }
        compose.onNodeWithText("Fallback").assertDoesNotExist()
        val title = compose.onNodeWithText("file.kt").assertIsDisplayed().getUnclippedBoundsInRoot()
        val line =
            compose.onNodeWithText("First line").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(title.bottom <= line.top)
    }
}
