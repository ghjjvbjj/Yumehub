package moe.yumeyuka.yumehub.feature.profile

import moe.yumeyuka.yumehub.data.repository.ContributionDay
import org.junit.Assert.*
import org.junit.Test

class ContributionGridTest {
    @Test
    fun partialWeeksAndStreakAcrossBoundary() {
        val grid =
            ContributionGrid(
                listOf(0, 1, 2, 1, 0, 1).mapIndexed { i, count ->
                    ContributionDay("2024-01-0${i+5}", count, count)
                },
            )
        assertEquals(2, grid.columns)
        assertNull(grid.index(0, 4))
        assertEquals(0, grid.index(0, 5))
        assertEquals(2, grid.index(1, 0))
        assertNull(grid.index(1, 4))
        assertEquals(4, grid.active)
        assertEquals(3, grid.longest)
    }
}
