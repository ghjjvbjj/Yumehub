package moe.yumeyuka.yumehub.ui

import moe.yumeyuka.yumehub.data.cache.DataDomain
import moe.yumeyuka.yumehub.data.cache.DataFreshness
import moe.yumeyuka.yumehub.ui.component.PagingSlotKeys
import moe.yumeyuka.yumehub.ui.navigation.PageRefreshGate
import org.junit.Assert.*
import org.junit.Test

class PagingRefreshTest {
    @Test
    fun initialSlotsFollowEntitiesAcrossReorderingAndForgetRemovedItems() {
        val slots = PagingSlotKeys("list")
        val skeleton = slots.update(emptyList(), loading = false, initialLoading = true)
        val items = List(1000) { it.toString() }
        val first = slots.update(items, loading = false)
        assertEquals(skeleton, first.take(4))
        assertEquals(first.reversed(), slots.update(items.reversed(), loading = false))
        slots.update(items.drop(1), loading = false)
        val reloaded = slots.update(items, loading = false)
        assertNotEquals(first.first(), reloaded.first())
        assertEquals(first.drop(1), reloaded.drop(1))
    }

    @Test
    fun prependedEntityCannotClaimAppendSlot() {
        val slots = PagingSlotKeys("list")
        val loading = slots.update(listOf("a", "b"), loading = true)
        val prepended = slots.update(listOf("new", "a", "b"), loading = true)
        assertEquals(loading, prepended.drop(1))
        val loaded = slots.update(listOf("new", "a", "b", "c", "d"), loading = false)
        assertEquals(prepended, loaded.take(4))
        assertEquals(loaded.size, loaded.distinct().size)
    }

    @Test
    fun visiblePollHonorsIntervalAndResetsAfterDataChange() {
        val gate = PageRefreshGate()
        val interval = DataFreshness.ActiveMillis
        assertFalse(gate.acquire(0, emptyMap(), refreshInitially = false))
        assertEquals(interval, gate.millisUntilNextCheck(0))
        assertFalse(gate.acquire(interval - 1, emptyMap()))
        assertTrue(gate.acquire(interval, emptyMap()))
        val changed = mapOf(DataDomain.Work to 1L)
        assertTrue(gate.acquire(interval + 1, changed))
        assertEquals(interval, gate.millisUntilNextCheck(interval + 1))
        assertFalse(gate.acquire(interval * 3, changed, refreshOnExpiry = false))
        assertTrue(
            gate.acquire(interval * 3, mapOf(DataDomain.Work to 2L), refreshOnExpiry = false),
        )
    }
}
