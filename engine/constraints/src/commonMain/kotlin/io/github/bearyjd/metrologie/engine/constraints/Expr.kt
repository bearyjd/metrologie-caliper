package io.github.bearyjd.metrologie.engine.constraints

import kotlin.math.sqrt

/**
 * Forward-mode dual number: a value and its gradient with respect to the effective parameter vector.
 * Internal: used only to obtain Jacobian rows of measurement models without finite differences.
 */
internal class Dual(val v: Double, val d: DoubleArray) {
    operator fun plus(o: Dual) = Dual(v + o.v, DoubleArray(d.size) { d[it] + o.d[it] })
    operator fun minus(o: Dual) = Dual(v - o.v, DoubleArray(d.size) { d[it] - o.d[it] })
    operator fun times(o: Dual) = Dual(v * o.v, DoubleArray(d.size) { d[it] * o.v + v * o.d[it] })
    operator fun div(o: Dual) = Dual(v / o.v, DoubleArray(d.size) { (d[it] * o.v - v * o.d[it]) / (o.v * o.v) })
    operator fun unaryMinus() = Dual(-v, DoubleArray(d.size) { -d[it] })
    fun sqrt(): Dual { val s = sqrt(v); return Dual(s, DoubleArray(d.size) { d[it] / (2.0 * s) }) }
}

/**
 * A scalar expression over named template parameters: the measurement model `h(theta)` of a technique, an output
 * dimension, or an assumption's substitution. Expressions are immutable data; Jacobians come from forward-mode
 * automatic differentiation (no finite differences). Supported: constants, parameters, `+ - * /`, negation, `sqrt`.
 */
public sealed class Expr {
    /** Numeric constant. */
    public data class Const(val value: Double) : Expr()

    /** Reference to a template parameter by name. */
    public data class Param(val name: String) : Expr()

    internal data class Bin(val op: Char, val a: Expr, val b: Expr) : Expr()
    internal data class Neg(val a: Expr) : Expr()
    internal data class Sqrt(val a: Expr) : Expr()

    public operator fun plus(o: Expr): Expr = Bin('+', this, o)
    public operator fun minus(o: Expr): Expr = Bin('-', this, o)
    public operator fun times(o: Expr): Expr = Bin('*', this, o)
    public operator fun div(o: Expr): Expr = Bin('/', this, o)
    public operator fun unaryMinus(): Expr = Neg(this)
    public operator fun plus(o: Double): Expr = this + Const(o)
    public operator fun minus(o: Double): Expr = this - Const(o)
    public operator fun times(o: Double): Expr = this * Const(o)
    public operator fun div(o: Double): Expr = this / Const(o)

    /** Evaluates with parameter values from [env]. */
    public fun eval(env: (String) -> Double): Double = when (this) {
        is Const -> value
        is Param -> env(name)
        is Neg -> -a.eval(env)
        is Sqrt -> sqrt(a.eval(env))
        is Bin -> {
            val x = a.eval(env)
            val y = b.eval(env)
            when (op) { '+' -> x + y; '-' -> x - y; '*' -> x * y; else -> x / y }
        }
    }

    internal fun dual(env: (String) -> Dual, n: Int): Dual = when (this) {
        is Const -> Dual(value, DoubleArray(n))
        is Param -> env(name)
        is Neg -> -a.dual(env, n)
        is Sqrt -> a.dual(env, n).sqrt()
        is Bin -> {
            val x = a.dual(env, n)
            val y = b.dual(env, n)
            when (op) { '+' -> x + y; '-' -> x - y; '*' -> x * y; else -> x / y }
        }
    }

    /** Names of all parameters referenced. */
    public fun params(): Set<String> {
        val out = linkedSetOf<String>()
        collect(out)
        return out
    }

    private fun collect(out: MutableSet<String>) {
        when (this) {
            is Const -> {}
            is Param -> out += name
            is Neg -> a.collect(out)
            is Sqrt -> a.collect(out)
            is Bin -> { a.collect(out); b.collect(out) }
        }
    }

    /** Replaces parameters by expressions (one pass, with light constant folding). */
    public fun substitute(map: Map<String, Expr>): Expr = when (this) {
        is Const -> this
        is Param -> map[name] ?: this
        is Neg -> fold(Neg(a.substitute(map)))
        is Sqrt -> fold(Sqrt(a.substitute(map)))
        is Bin -> fold(Bin(op, a.substitute(map), b.substitute(map)))
    }

    /**
     * Fully parenthesised text, e.g. `((W - sw) / 2.0)`; read back node for node by [ExprReader].
     *
     * Not the same as `toString()`, which is the one Kotlin generates for each data class (`Param(name=W)`). Template
     * hashes are taken over that generated form ([TemplateDef.canonicalText]) and saved projects pin them, so neither the
     * node classes, their property names nor their `toString` may change.
     */
    public fun text(): String = when (this) {
        is Const -> value.toString()
        is Param -> name
        is Neg -> "(-${a.text()})"
        is Sqrt -> "sqrt(${a.text()})"
        is Bin -> "(${a.text()} $op ${b.text()})"
    }

    private companion object {
        fun fold(e: Expr): Expr = when (e) {
            is Neg -> if (e.a is Const) Const(-e.a.value) else e
            is Sqrt -> if (e.a is Const) Const(sqrt(e.a.value)) else e
            is Bin -> {
                val a = e.a
                val b = e.b
                when {
                    a is Const && b is Const -> Const(Bin(e.op, a, b).eval { 0.0 })
                    e.op == '+' && a is Const && a.value == 0.0 -> b
                    (e.op == '+' || e.op == '-') && b is Const && b.value == 0.0 -> a
                    e.op == '*' && a is Const && a.value == 1.0 -> b
                    e.op == '*' && b is Const && b.value == 1.0 -> a
                    e.op == '*' && ((a is Const && a.value == 0.0) || (b is Const && b.value == 0.0)) -> Const(0.0)
                    else -> e
                }
            }
            else -> e
        }
    }
}

/** Parameter reference. */
public fun p(name: String): Expr = Expr.Param(name)

/** Constant. */
public fun c(value: Double): Expr = Expr.Const(value)

/** Square root. */
public fun sqrt(e: Expr): Expr = Expr.Sqrt(e)

public operator fun Double.plus(e: Expr): Expr = Expr.Const(this) + e
public operator fun Double.minus(e: Expr): Expr = Expr.Const(this) - e
public operator fun Double.times(e: Expr): Expr = Expr.Const(this) * e
public operator fun Double.div(e: Expr): Expr = Expr.Const(this) / e
