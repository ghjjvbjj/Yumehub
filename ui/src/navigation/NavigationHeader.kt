package moe.yumeyuka.yumehub.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderSpec

/** 页面只发布标题和操作，转场和手势进度均由 GlasmioNavigationScaffold 管理。 */
@Stable
class PageHeader {
    var historyEnabled by mutableStateOf(false)
        internal set

    var historyTitle by mutableStateOf("")
        internal set

    var spec by mutableStateOf(GlasmioHeaderSpec(title = ""))
        internal set
}

val LocalPageHeaderBottom = compositionLocalOf<Dp?> { null }
val LocalPageHeader = staticCompositionLocalOf<PageHeader?> { null }
internal val LocalHeaderActionsSink = staticCompositionLocalOf<HeaderActionsSink?> { null }

@Stable
internal class HeaderActionsSink {
    private var owner: Any? = null
    var actions by mutableStateOf(emptyList<GlasmioHeaderAction>())
        private set

    fun publish(owner: Any, actions: List<GlasmioHeaderAction>) {
        this.owner = owner
        this.actions = actions
    }

    fun clear(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        actions = emptyList()
    }
}
