package moe.yumeyuka.yumehub.ui

import io.github.neoruaa.glasmio.scaffold.navigation.IosNavigationTransitionEffects
import org.junit.Assert.assertNotNull
import org.junit.Test

class NavigationRuntimeTest {
    @Test
    fun glasmioDefaultTransitionEffectsLoadOnTheAppClasspath() {
        assertNotNull(IosNavigationTransitionEffects)
    }
}
