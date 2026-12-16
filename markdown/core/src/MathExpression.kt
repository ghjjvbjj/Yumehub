package moe.yumeyuka.markdown.core

/** A bounded subset of TeX, without macro expansion, file access or executable commands. */
sealed interface MathExpression {
    data class Text(val value: String) : MathExpression

    data class Row(val items: List<MathExpression>) : MathExpression

    data class Fraction(val top: MathExpression, val bottom: MathExpression) : MathExpression

    data class Root(val body: MathExpression) : MathExpression

    data class Scripts(
        val base: MathExpression,
        val upper: MathExpression?,
        val lower: MathExpression?,
    ) : MathExpression
}

fun parseMathExpression(source: String): MathExpression? {
    if (source.isBlank() || source.length > 1024) return null
    return try {
        MathReader(source).row(0)
    } catch (_: IllegalArgumentException) {
        null
    }
}

private val symbols =
    mapOf(
        "alpha" to "α",
        "beta" to "β",
        "gamma" to "γ",
        "delta" to "δ",
        "epsilon" to "ϵ",
        "varepsilon" to "ε",
        "zeta" to "ζ",
        "eta" to "η",
        "theta" to "θ",
        "iota" to "ι",
        "kappa" to "κ",
        "lambda" to "λ",
        "mu" to "μ",
        "nu" to "ν",
        "xi" to "ξ",
        "pi" to "π",
        "rho" to "ρ",
        "sigma" to "σ",
        "tau" to "τ",
        "upsilon" to "υ",
        "phi" to "ϕ",
        "varphi" to "φ",
        "chi" to "χ",
        "psi" to "ψ",
        "omega" to "ω",
        "Delta" to "Δ",
        "Gamma" to "Γ",
        "Theta" to "Θ",
        "Sigma" to "Σ",
        "Omega" to "Ω",
        "Lambda" to "Λ",
        "Phi" to "Φ",
        "Psi" to "Ψ",
        "Pi" to "Π",
        "infty" to "∞",
        "pm" to "±",
        "times" to "×",
        "div" to "÷",
        "cdot" to "·",
        "ldots" to "…",
        "cdots" to "⋯",
        "le" to "≤",
        "leq" to "≤",
        "ge" to "≥",
        "geq" to "≥",
        "neq" to "≠",
        "approx" to "≈",
        "equiv" to "≡",
        "to" to "→",
        "rightarrow" to "→",
        "Rightarrow" to "⇒",
        "in" to "∈",
        "notin" to "∉",
        "forall" to "∀",
        "exists" to "∃",
        "sum" to "∑",
        "prod" to "∏",
        "int" to "∫",
        "partial" to "∂",
        "nabla" to "∇",
        "sin" to "sin",
        "cos" to "cos",
        "tan" to "tan",
        "lim" to "lim",
        "log" to "log",
        "ln" to "ln",
        "exp" to "exp",
        "quad" to "\u2003",
        "," to "\u2009",
        " " to " ",
        "{" to "{",
        "}" to "}",
        "%" to "%",
        "_" to "_",
    )

private class MathReader(val input: String) {
    var index = 0
    var atoms = 0

    fun peek(): Char? {
        while (input.getOrNull(index)?.isWhitespace() == true) index++
        return input.getOrNull(index)
    }

    fun row(depth: Int): MathExpression {
        val terms = mutableListOf<MathExpression>()
        while (peek() != null && peek() != '}') {
            val base = atom(depth)
            var upper: MathExpression? = null
            var lower: MathExpression? = null
            while (peek() == '^' || peek() == '_') {
                if (input[index++] == '^') {
                    require(upper == null)
                    upper = atom(depth + 1)
                } else {
                    require(lower == null)
                    lower = atom(depth + 1)
                }
            }
            val term =
                if (upper == null && lower == null) base
                else MathExpression.Scripts(base, upper, lower)
            val previous = terms.lastOrNull()
            if (previous is MathExpression.Text && term is MathExpression.Text) {
                terms[terms.lastIndex] = MathExpression.Text(previous.value + term.value)
            } else terms += term
        }
        require(terms.isNotEmpty() && (depth > 0 || index == input.length))
        return terms.singleOrNull() ?: MathExpression.Row(terms)
    }

    fun atom(depth: Int): MathExpression {
        require(depth <= 16 && ++atoms <= 256)
        val ch = requireNotNull(peek())
        index++
        require(ch !in "}^_&%$#~" && !ch.isSurrogate())
        if (ch == '{') {
            val body = row(depth + 1)
            require(peek() == '}')
            index++
            return body
        }
        if (ch != '\\') return MathExpression.Text(if (ch == '-') "−" else ch.toString())
        val start = index
        require(index < input.length)
        while (input.getOrNull(index)?.isLetter() == true) index++
        if (index == start) index++
        return when (val command = input.substring(start, index)) {
            "frac",
            "dfrac",
            "tfrac" -> MathExpression.Fraction(atom(depth + 1), atom(depth + 1))
            "sqrt" -> {
                require(peek() != '[')
                MathExpression.Root(atom(depth + 1))
            }
            "text",
            "mathrm" -> {
                require(peek() == '{')
                index++
                val end = input.indexOf('}', index)
                require(end > index)
                val text = input.substring(index, end)
                require(text.none { it in "{\\^_" })
                index = end + 1
                MathExpression.Text(text)
            }
            else -> MathExpression.Text(requireNotNull(symbols[command]))
        }
    }
}
