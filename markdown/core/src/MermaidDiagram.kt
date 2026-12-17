package moe.yumeyuka.markdown.core

/** Deliberately rejects unsupported statements rather than drawing a partial diagram. */
data class MermaidDiagram(val direction: Direction, val nodes: List<Node>, val edges: List<Edge>) {
    enum class Direction {
        LR,
        RL,
        TD,
        BT,
        SEQUENCE,
    }

    enum class Shape {
        BOX,
        ROUND,
        DECISION,
    }

    data class Node(val id: String, val label: String, val shape: Shape, val rank: Int)

    data class Edge(
        val from: String,
        val to: String,
        val label: String,
        val dashed: Boolean,
        val arrow: Boolean,
    )
}

private val graphHeader = Regex("(?:graph|flowchart)\\s+(LR|RL|TD|TB|BT)")
private const val ID = "[a-zA-Z0-9_]+"
private val graphNode = Regex("""($ID)(?:\[([^\[\]]+)\]|\(([^()]+)\)|\{([^{}]+)\})?""")
private val graphArrow = Regex("""(-->|---|-\.->)(?:\|([^|]+)\|)?|--\s+([^>]+?)\s+-->""")
private val participant = Regex("participant\\s+($ID)(?:\\s+as\\s+(.+))?")
private val message = Regex("($ID)\\s*(--?>>)\\s*($ID)\\s*:\\s*(.+)")

fun parseMermaidDiagram(source: String): MermaidDiagram? {
    if (source.length > 8192) return null
    val lines =
        source.split('\n', ';').map { it.trim() }.filterNot { it.isEmpty() || it.startsWith("%%") }
    val header = lines.firstOrNull() ?: return null
    val direction =
        if (header == "sequenceDiagram") MermaidDiagram.Direction.SEQUENCE
        else {
            val code = graphHeader.matchEntire(header)?.groupValues?.get(1) ?: return null
            MermaidDiagram.Direction.valueOf(if (code == "TB") "TD" else code)
        }
    val nodes = linkedMapOf<String, MermaidDiagram.Node>()
    val edges = mutableListOf<MermaidDiagram.Edge>()
    fun add(
        id: String,
        label: String = "",
        shape: MermaidDiagram.Shape = MermaidDiagram.Shape.BOX,
    ) {
        if (id !in nodes || label.isNotEmpty())
            nodes[id] =
                MermaidDiagram.Node(id, label.ifEmpty { id }.removeSurrounding("\""), shape, 0)
    }
    for (line in lines.drop(1)) {
        if (direction == MermaidDiagram.Direction.SEQUENCE) {
            val declaration = participant.matchEntire(line)
            if (declaration != null) {
                add(declaration.groupValues[1], declaration.groupValues[2])
                continue
            }
            val (from, type, to, label) = message.matchEntire(line)?.destructured ?: return null
            if (from == to) return null
            add(from)
            add(to)
            edges += MermaidDiagram.Edge(from, to, label, type.startsWith("--"), true)
        } else {
            var rest = line
            fun takeNode(): String? {
                val (id, box, round, decision) =
                    graphNode.matchAt(rest, 0)?.let {
                        rest = rest.drop(it.value.length).trimStart()
                        it.destructured
                    } ?: return null
                if (id in setOf("end", "subgraph", "style", "click", "classDef", "direction"))
                    return null
                val shape =
                    when {
                        round.isNotEmpty() -> MermaidDiagram.Shape.ROUND
                        decision.isNotEmpty() -> MermaidDiagram.Shape.DECISION
                        else -> MermaidDiagram.Shape.BOX
                    }
                add(id, box + round + decision, shape)
                return id
            }
            var from = takeNode() ?: return null
            while (rest.isNotEmpty()) {
                val arrow = graphArrow.matchAt(rest, 0) ?: return null
                val (type, label, alternate) = arrow.destructured
                rest = rest.drop(arrow.value.length).trimStart()
                val to = takeNode() ?: return null
                edges +=
                    MermaidDiagram.Edge(from, to, label + alternate, type == "-.->", type != "---")
                from = to
            }
        }
        if (nodes.size > 32 || edges.size > 48) return null
    }
    if (
        nodes.isEmpty() ||
            nodes.values.any { it.label.length > 80 } ||
            edges.any { it.label.length > 100 }
    )
        return null
    if (direction != MermaidDiagram.Direction.SEQUENCE) {
        // Longest-path layers; cyclic graphs require a different routing algorithm.
        repeat(nodes.size) {
            for (edge in edges) {
                val target = nodes.getValue(edge.to)
                val rank = nodes.getValue(edge.from).rank + 1
                if (rank >= nodes.size) return null
                if (rank > target.rank) nodes[edge.to] = target.copy(rank = rank)
            }
        }
        if (edges.any { nodes.getValue(it.to).rank != nodes.getValue(it.from).rank + 1 })
            return null
    }
    return MermaidDiagram(direction, nodes.values.toList(), edges)
}
