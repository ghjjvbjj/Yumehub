package moe.yumeyuka.yumehub.data.repository

import java.time.LocalDate
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ProfileContributionsTest {
    private fun sample(start: String, length: Int): JsonObject {
        val first = LocalDate.parse(start)
        val weeks =
            (0 until length).chunked(7).joinToString { week ->
                val days = week.joinToString { i ->
                    """{"date":"${first.plusDays(i.toLong())}","contributionCount":2,"contributionLevel":"FOURTH_QUARTILE"}"""
                }
                """{"contributionDays":[$days]}"""
            }
        return Json.parseToJsonElement(
                """{"user":{"contributionsCollection":{
            "contributionYears":[2024,2026,2024],"totalCommitContributions":14,
            "totalIssueContributions":2,"totalPullRequestContributions":3,"totalPullRequestReviewContributions":4,
            "contributionCalendar":{"totalContributions":${length * 2},"weeks":[$weeks]}}}}""",
            )
            .jsonObject
    }

    @Test
    fun rollingYearCanStartOnPreviousSunday() {
        val result = parseContributions(sample("2025-12-14", 368))
        assertEquals(368, result.days.size)
        assertEquals(ContributionDay("2026-12-16", 2, 4), result.days.last())
        assertEquals(listOf(2026, 2024), result.years)
        assertEquals(736, result.total)
        assertEquals(14, result.commits)
    }

    @Test
    fun leapYearAndRollingQueryVariables() {
        val result = parseContributions(sample("2024-01-01", 366))
        assertEquals("2024-02-29", result.days[59].date)
        assertEquals("2024-12-31", result.days.last().date)
        assertEquals(setOf("login"), contributionVariables("a", null).keys)
        assertEquals(
            "2024-12-31T23:59:59Z",
            contributionVariables("a", 2024)["to"]?.jsonPrimitive?.content,
        )
    }
}
