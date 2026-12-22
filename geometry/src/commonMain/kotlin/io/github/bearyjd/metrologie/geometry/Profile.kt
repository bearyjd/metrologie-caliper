package io.github.bearyjd.metrologie.geometry

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * A planar region: one outer ring and zero or more hole rings. The constructor normalises orientation (outer
 * counter-clockwise, holes clockwise), rejects rings with fewer than 3 points, zero area or repeated consecutive
 * points. Collinear points are kept: they are vertices of the side walls and must stay vertices of the caps.
 * [vertices] is the concatenation outer + holes; triangle indices refer to it.
 */
public class Profile(outer: List<Vec2>, holes: List<List<Vec2>> = emptyList()) {
    public val outer: List<Vec2> = orient(outer, ccw = true)
    public val holes: List<List<Vec2>> = holes.map { orient(it, ccw = false) }
    public val rings: List<List<Vec2>> get() = listOf(this.outer) + this.holes
    public val vertices: List<Vec2> = rings.flatten()

    /** Start index into [vertices] of each ring. */
    public val ringStarts: List<Int> = run {
        var s = 0
        rings.map { r -> s.also { s += r.size } }
    }

    /** Area of the region (outer minus holes). */
    public val area: Double get() = signedArea(this.outer) + this.holes.sumOf { signedArea(it) }

    private fun orient(ring: List<Vec2>, ccw: Boolean): List<Vec2> {
        if (ring.size < 3) throw GeometryException("ring needs at least 3 points")
        for (i in ring.indices) if (ring[i] == ring[(i + 1) % ring.size]) throw GeometryException("repeated consecutive point at $i")
        val a = signedArea(ring)
        if (a == 0.0) throw GeometryException("ring has zero area")
        return if ((a > 0) == ccw) ring else ring.reversed()
    }
}

/** 2D outline builders. All lengths in millimetres. */
public object Profiles {
    /** Number of segments of a regular polygon inscribed in a circle so the chord error (sagitta) is <= [chordTol]; a multiple of 4. */
    public fun circleSegments(radius: Double, chordTol: Double): Int {
        require(radius > 0 && chordTol > 0) { "radius and tolerance must be positive" }
        val raw = if (chordTol >= radius) 8.0 else ceil(PI / acos(1.0 - chordTol / radius))
        val n = raw.coerceIn(8.0, 4096.0).toInt()
        return (n + 3) / 4 * 4
    }

    /** Counter-clockwise circle; vertices at the quadrant points are exact. Vertices lie on the circle (inscribed polygon). */
    public fun circle(cx: Double, cy: Double, radius: Double, chordTol: Double = 0.005): List<Vec2> =
        regular(cx, cy, radius, circleSegments(radius, chordTol))

    /** The regular polygon behind [circle] with a given number of corners [n], a multiple of 4. */
    internal fun regular(cx: Double, cy: Double, radius: Double, n: Int): List<Vec2> {
        if (n < 4 || n % 4 != 0) throw GeometryException("segments must be a positive multiple of 4")
        val q = n / 4
        return (0 until n).map { i ->
            val (c, s) = if (i % q == 0) {
                when (i / q) { 0 -> 1.0 to 0.0; 1 -> 0.0 to 1.0; 2 -> -1.0 to 0.0; else -> 0.0 to -1.0 }
            } else cos(2 * PI * i / n) to sin(2 * PI * i / n)
            Vec2(cx + radius * c, cy + radius * s)
        }
    }

    /** Area of the inscribed regular n-gon used by [circle]. */
    public fun inscribedArea(radius: Double, n: Int): Double = n / 2.0 * radius * radius * sin(2 * PI / n)

    public fun rect(x0: Double, y0: Double, x1: Double, y1: Double): List<Vec2> =
        listOf(Vec2(x0, y0), Vec2(x1, y0), Vec2(x1, y1), Vec2(x0, y1))

    /** Stadium (slot) from centre point A to centre point B with total [width]; semicircular ends tessellated by [chordTol]. */
    public fun stadium(ax: Double, ay: Double, bx: Double, by: Double, width: Double, chordTol: Double = 0.005): List<Vec2> {
        val r = width / 2
        val d = Vec2(bx - ax, by - ay)
        if (d.length == 0.0) throw GeometryException("slot has zero length")
        val base = atan2(d.y, d.x)
        val half = (circleSegments(r, chordTol) / 2).coerceAtLeast(4)
        val pts = ArrayList<Vec2>()
        for (i in 0..half) { val a = base - PI / 2 + PI * i / half; pts += Vec2(bx + r * cos(a), by + r * sin(a)) }
        for (i in 0..half) { val a = base + PI / 2 + PI * i / half; pts += Vec2(ax + r * cos(a), ay + r * sin(a)) }
        return pts
    }

    /** L-shaped outline: legs of outer length [a] (along x) and [b] (along y), leg thicknesses [tx] (vertical leg) and [ty] (horizontal leg). */
    public fun lShape(a: Double, b: Double, tx: Double, ty: Double): List<Vec2> {
        if (tx <= 0 || ty <= 0 || tx >= a || ty >= b) throw GeometryException("L-shape thickness out of range")
        return listOf(Vec2(0.0, 0.0), Vec2(a, 0.0), Vec2(a, ty), Vec2(tx, ty), Vec2(tx, b), Vec2(0.0, b))
    }
}
