package moe.yumeyuka.yumehub.data.repository

import kotlinx.serialization.json.*

data class BlameRange(
    val first: Int,
    val last: Int,
    val age: Int,
    val oid: String,
    val parent: String?,
    val message: String,
    val time: String,
    val author: String?,
    val avatar: String?,
)

class WorkspaceBlame(val ranges: List<BlameRange>) {
    init {
        var previous = 0
        ranges.forEach {
            require(it.first > previous && it.last >= it.first)
            previous = it.last
        }
    }

    fun at(line: Int): BlameRange? {
        val index = ranges.binarySearch {
            when {
                it.last < line -> -1
                it.first > line -> 1
                else -> 0
            }
        }
        return ranges.getOrNull(index)
    }
}

internal const val BlameQuery =
    """
    query WorkspaceBlame(${'$'}owner: String!, ${'$'}name: String!, ${'$'}revision: String!, ${'$'}path: String!) {
      repository(owner: ${'$'}owner, name: ${'$'}name) {
        object(expression: ${'$'}revision) { ... on Commit {
          oid
          blame(path: ${'$'}path) { ranges {
            startingLine endingLine age
            commit { oid messageHeadline committedDate author { name avatarUrl user { login } }
                     parents(first: 1) { nodes { oid } } }
          } }
        } }
      }
    }
"""

internal fun parseBlame(data: JsonObject, revision: String): WorkspaceBlame {
    val target = data.graphObject("repository").graphObject("object")
    if (target.graphRequiredText("oid") != revision) throw WorkspaceFileConflict()
    return WorkspaceBlame(
        target.graphObject("blame").getValue("ranges").jsonArray.map { item ->
            val range = item.jsonObject
            val commit = range.graphObject("commit")
            val author = commit["author"] as? JsonObject
            BlameRange(
                range.graphRequiredText("startingLine").toInt(),
                range.graphRequiredText("endingLine").toInt(),
                range.graphRequiredText("age").toInt().coerceIn(1, 10),
                commit.graphRequiredText("oid"),
                commit.graphObject("parents").graphNodes().firstOrNull()?.graphText("oid"),
                commit.graphText("messageHeadline").orEmpty(),
                commit.graphRequiredText("committedDate"),
                (author?.get("user") as? JsonObject)?.graphText("login")
                    ?: author?.graphText("name"),
                author?.graphText("avatarUrl"),
            )
        },
    )
}
