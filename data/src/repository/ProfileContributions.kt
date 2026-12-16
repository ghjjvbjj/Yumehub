package moe.yumeyuka.yumehub.data.repository

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable data class ContributionDay(val date: String, val count: Int, val level: Int)

@Serializable
data class ProfileContributions(
    val years: List<Int>,
    val total: Int,
    val commits: Int,
    val issues: Int,
    val pulls: Int,
    val reviews: Int,
    val days: List<ContributionDay>,
)

internal const val ContributionsQuery =
    """
    query ProfileContributions(${'$'}login: String!, ${'$'}from: DateTime, ${'$'}to: DateTime) {
      user(login: ${'$'}login) {
        contributionsCollection(from: ${'$'}from, to: ${'$'}to) {
          contributionYears totalCommitContributions totalIssueContributions
          totalPullRequestContributions totalPullRequestReviewContributions
          contributionCalendar {
            totalContributions
            weeks { contributionDays { date contributionCount contributionLevel } }
          }
        }
      }
    }
"""

internal fun contributionVariables(login: String, year: Int?) = buildJsonObject {
    put("login", login)
    if (year != null) {
        require(year in 1970..9999)
        put("from", "$year-01-01T00:00:00Z")
        put("to", "$year-12-31T23:59:59Z")
    }
}

internal fun parseContributions(data: JsonObject): ProfileContributions {
    val collection = data.graphObject("user").graphObject("contributionsCollection")
    val calendar = collection.graphObject("contributionCalendar")
    fun JsonObject.count(key: String) = graphRequiredText(key).toInt().also { require(it >= 0) }
    val days =
        calendar.getValue("weeks").jsonArray.flatMap { week ->
            week.jsonObject.getValue("contributionDays").jsonArray.map { item ->
                val day = item.jsonObject
                val count = day.count("contributionCount")
                val level =
                    when (day.graphText("contributionLevel")) {
                        "FOURTH_QUARTILE" -> 4
                        "THIRD_QUARTILE" -> 3
                        "SECOND_QUARTILE" -> 2
                        else -> if (count > 0) 1 else 0
                    }
                ContributionDay(day.graphRequiredText("date"), count, level)
            }
        }
    // GitHub returns partial first and last weeks. The grid indexes by calendar day.
    require(days.size in 1..(54 * 7))
    val first = LocalDate.parse(days.first().date)
    days.forEachIndexed { index, day ->
        require(first.plusDays(index.toLong()) == LocalDate.parse(day.date))
    }
    return ProfileContributions(
        collection
            .getValue("contributionYears")
            .jsonArray
            .map { it.jsonPrimitive.int }
            .distinct()
            .sortedDescending(),
        calendar.count("totalContributions"),
        collection.count("totalCommitContributions"),
        collection.count("totalIssueContributions"),
        collection.count("totalPullRequestContributions"),
        collection.count("totalPullRequestReviewContributions"),
        days,
    )
}
