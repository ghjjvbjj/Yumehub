package moe.yumeyuka.yumehub.data.repository

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class WorkspaceBlameTest {
    private val sample =
        Json.parseToJsonElement(
                """{"repository":{"object":{"oid":"head","blame":{"ranges":[
        {"startingLine":1,"endingLine":8,"age":1,"commit":{"oid":"foo","committedDate":"2025-12-01","author":{"name":"Author","user":{"login":"me"}},"parents":{"nodes":[{"oid":"before"}]}}},
        {"startingLine":9,"endingLine":12,"age":10,"commit":{"oid":"bar","committedDate":"2024-12-01","author":null,"parents":{"nodes":[]}}}
    ]}}}}""",
            )
            .jsonObject

    @Test
    fun inclusiveRangesAndMissingAuthor() {
        val blame = parseBlame(sample, "head")
        assertNull(blame.at(0))
        assertEquals("me", blame.at(1)?.author)
        assertEquals("before", blame.at(8)?.parent)
        assertEquals("bar", blame.at(9)?.oid)
        assertNull(blame.at(12)?.author)
        assertNull(blame.at(12)?.parent)
        assertNull(blame.at(13))
    }

    @Test(expected = WorkspaceFileConflict::class)
    fun rejectStaleRevision() {
        parseBlame(sample, "other")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectOverlappingRanges() {
        val first = parseBlame(sample, "head").ranges.first()
        WorkspaceBlame(listOf(first, first))
    }
}
