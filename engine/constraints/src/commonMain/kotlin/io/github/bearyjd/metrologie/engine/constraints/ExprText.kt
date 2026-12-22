package io.github.bearyjd.metrologie.engine.constraints

/** [at] is the 0-based character of the expression text where reading stopped. */
internal class ExprSyntaxException(val at: Int, message: String) : Exception(message)

/**
 * Reads the text form of an [Expr]: numbers, parameter names, `+ - * /` with the usual precedence (left to right),
 * a leading minus, `sqrt(...)` and parentheses.
 *
 * It is the exact inverse of [Expr.text]: the tree comes back node for node, not just an equal value, because the
 * template hash is taken over the tree. The one place where this needs care is a minus before a number: `-1.0` is the
 * constant, and `(-1.0)`, alone in its parentheses, is the negation of `1.0`, which is how `text` writes the two.
 */
internal class ExprReader(private val s: String) {
    private var i = 0

    fun read(): Expr {
        if (s.length > MAX_LENGTH) fail("expression is longer than $MAX_LENGTH characters", 0)
        val e = sum()
        if (i < s.length) fail("unexpected '${s[i]}'")
        return e
    }

    private fun fail(message: String, at: Int = i): Nothing = throw ExprSyntaxException(at, message)

    /** Skips spaces and returns the next character, or a NUL at the end. */
    private fun next(): Char {
        while (i < s.length && s[i] == ' ') i++
        return if (i < s.length) s[i] else '\u0000'
    }

    private fun sum(): Expr {
        var e = product()
        while (true) e = when (next()) { '+' -> { i++; e + product() } '-' -> { i++; e - product() } else -> return e }
    }

    private fun product(): Expr {
        var e = signed()
        while (true) e = when (next()) { '*' -> { i++; e * signed() } '/' -> { i++; e / signed() } else -> return e }
    }

    private fun signed(): Expr {
        if (next() != '-') return primary()
        i++
        if (i < s.length && s[i] in '0'..'9') return Expr.Const(-number())
        return -signed()
    }

    private fun primary(): Expr {
        val ch = next()
        return when {
            ch == '(' -> {
                i++
                val negative = next() == '-'
                val e = sum()
                close()
                if (negative && e is Expr.Const) Expr.Neg(Expr.Const(-e.value)) else e
            }
            ch in '0'..'9' -> Expr.Const(number())
            ch in 'A'..'Z' || ch in 'a'..'z' -> {
                val from = i
                while (i < s.length && (s[i] in 'A'..'Z' || s[i] in 'a'..'z' || s[i] in '0'..'9' || s[i] == '_')) i++
                val name = s.substring(from, i)
                when {
                    name == "sqrt" -> {
                        if (next() != '(') fail("'(' was expected after sqrt")
                        i++
                        val e = sum()
                        close()
                        sqrt(e)
                    }
                    next() == '(' -> fail("unknown function '$name' (only sqrt is supported)", from)
                    name.length > TemplateJson.MAX_ID -> fail("name is longer than ${TemplateJson.MAX_ID} characters", from)
                    else -> p(name)
                }
            }
            i >= s.length -> fail("the expression ends too early")
            else -> fail("unexpected '$ch'")
        }
    }

    private fun close() {
        if (next() != ')') fail(if (i < s.length) "unexpected '${s[i]}', ')' was expected" else "a ')' is missing")
        i++
    }

    private fun number(): Double {
        val from = i
        fun digits() { val d = i; while (i < s.length && s[i] in '0'..'9') i++; if (i == d) fail("a digit was expected") }
        digits()
        if (i < s.length && s[i] == '.') { i++; digits() }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            digits()
        }
        val v = s.substring(from, i).toDouble()
        if (!v.isFinite()) fail("number is too large", from)
        return v
    }

    internal companion object {
        /** Bounds the depth of the tree, which every reader of an [Expr] walks recursively. */
        const val MAX_LENGTH = 1000
    }
}
