package moe.yumeyuka.yumehub.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplayTransitionEffects
import androidx.navigationevent.compose.NavigationBackHandler
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavDisplay
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavHeaderMotion
import io.github.neoruaa.glasmio.scaffold.navigation.IosNavigationTransitionEffects
import io.github.neoruaa.glasmio.scaffold.navigation.iosTransitionSpec

private val tabEffects =
    NavDisplayTransitionEffects(
        enableCornerClip = false,
        dimAmount = 0f,
        blockInputDuringTransition = false,
    )

/** 系统预测返回和页内拖动共用一个场景栈，手势取消不修改业务栈。 */
@Composable
fun <T : Any> RouteDisplay(
    entries: List<NavEntry<T>>,
    motion: GlasmioNavHeaderMotion,
    retainedKeys: Set<Any>,
    tabTransition: Boolean,
    backEnabled: Boolean,
    onBack: () -> Unit,
) {
    val scenes =
        rememberSceneState(
            entries = entries,
            sceneStrategies = remember { listOf(SinglePaneSceneStrategy<T>()) },
            onBack = onBack,
        )
    val events = rememberNavigationEventState(scenes)
    val canPop = backEnabled && scenes.currentScene.previousEntries.isNotEmpty()
    NavigationBackHandler(state = events, isBackEnabled = canPop, onBackCompleted = onBack)

    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current.density
    val push = remember(direction, density) { iosTransitionSpec<T>(direction, density) }
    GlasmioNavDisplay(
        sceneState = scenes,
        motion = motion,
        navigationEventState = events,
        modifier = Modifier.fillMaxSize(),
        retainedTabKeys = retainedKeys,
        swipeBackEnabled = canPop,
        onBack = onBack,
        transitionSpec = {
            if (
                initialState.entries.last().contentKey in retainedKeys &&
                    targetState.entries.last().contentKey in retainedKeys
            ) {
                fadeIn() togetherWith fadeOut()
            } else push()
        },
        transitionEffects = if (tabTransition) tabEffects else IosNavigationTransitionEffects,
    )
}
