package io.github.bearyjd.metrologie.geometry

import kotlin.math.abs
import kotlin.math.max

/**
 * Ear-clipping triangulation of a [Profile] (polygon with holes).
 *
 * Holes are joined to the outer ring by zero-width bridges (Eberly): holes are processed by descending maximum x,
 * a ray is cast from the hole's rightmost vertex in +x to the nearest edge of the combined polygon, and the hole is
 * joined to the visible vertex (the nearest vertex inside the triangle swept by the ray if there is one). A vertex
 * that already carries a bridge is in the ring more than once; only the copy that has the hole on its inner side will
 * do, because the ring would cross itself at any other.
 * The weakly simple result is then ear-clipped. No vertex is ever dropped, so collinear points stay vertices and
 * the cap triangles share every edge with the side walls (no T-junctions). Zero-area ears are clipped only when no
 * proper ear exists. Triangle indices refer to [Profile.vertices]; every triangle is counter-clockwise.
 * Worst case O(n^3), typical O(n^2); intended for profiles of a few thousand vertices at most.
 */
public object Triangulator {
    private class Node(val idx: Int, val x: Double, val y: Double) {
        var prev: Node = this
        var next: Node = this
    }

    public fun triangulate(profile: Profile): IntArray {
        val v = profile.vertices
        val extent = max(1.0, v.maxOf { max(abs(it.x), abs(it.y)) })
        val epsA = 1e-12 * extent * extent
        val epsL = 1e-12 * extent

        fun ring(start: Int, size: Int): Node {
            val nodes = (0 until size).map { Node(start + it, v[start + it].x, v[start + it].y) }
            for (i in nodes.indices) { nodes[i].next = nodes[(i + 1) % size]; nodes[i].prev = nodes[(i + size - 1) % size] }
            return nodes[0]
        }

        val head = ring(0, profile.outer.size)
        val holeRings = profile.holes.indices.map { hi ->
            val start = profile.ringStarts[hi + 1]
            val h = ring(start, profile.holes[hi].size)
            var best = h; var p = h.next
            while (p !== h) { if (p.x > best.x) best = p; p = p.next }
            best
        }.sortedByDescending { it.x }
        for (m in holeRings) {
            val k = findBridge(m, head, epsA, epsL)
            // Splice: K -> M -> ...hole... -> M' -> K' -> K.next
            val k2 = Node(k.idx, k.x, k.y)
            val m2 = Node(m.idx, m.x, m.y)
            val hp = m.prev
            val kn = k.next
            hp.next = m2; m2.prev = hp
            m2.next = k2; k2.prev = m2
            k2.next = kn; kn.prev = k2
            k.next = m; m.prev = k
        }
        return earClip(head, countNodes(head), epsA)
    }

    private fun countNodes(head: Node): Int { var n = 0; var p = head; do { n++; p = p.next } while (p !== head); return n }

    private fun cross(a: Node, b: Node, c: Node): Double = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)

    private fun inTriangle(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, px: Double, py: Double, eps: Double): Boolean {
        val d1 = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
        val d2 = (cx - bx) * (py - by) - (cy - by) * (px - bx)
        val d3 = (ax - cx) * (py - cy) - (ay - cy) * (px - cx)
        val neg = d1 < -eps || d2 < -eps || d3 < -eps
        val pos = d1 > eps || d2 > eps || d3 > eps
        return !(neg && pos)
    }

    private fun findBridge(m: Node, head: Node, epsA: Double, epsL: Double): Node {
        var bestX = Double.POSITIVE_INFINITY
        var hit: Node? = null
        var exact = false
        var p = head
        do {
            val q = p.next
            // The inside is left of an edge, so the ray leaves through one that goes up. A bridge is an edge in both directions.
            if (p.y != q.y && p.y <= m.y && q.y >= m.y) {
                val x = p.x + (m.y - p.y) * (q.x - p.x) / (q.y - p.y)
                if (x >= m.x - epsL && x < bestX - epsL) {
                    bestX = x
                    when {
                        // Both coordinates: every point of a vertical edge has the x of its ends.
                        abs(x - p.x) <= epsL && abs(m.y - p.y) <= epsL -> { hit = p; exact = true }
                        abs(x - q.x) <= epsL && abs(m.y - q.y) <= epsL -> { hit = q; exact = true }
                        else -> { hit = if (p.x >= q.x - epsL) p else q; exact = false }
                    }
                }
            }
            p = q
        } while (p !== head)
        val h = hit ?: throw GeometryException("hole is not inside the outer ring (no ray hit)")
        if (exact) return copyFacing(h, m)
        // Nearest vertex inside triangle (M, I, P) that has M on its inner side wins, by smallest angle to the ray. Not only
        // reflex ones: a bridge can split a reflex corner into two convex copies.
        var best = h
        var bestTan = abs(h.y - m.y) / max(h.x - m.x, epsL)
        var bestDist = (h.x - m.x) * (h.x - m.x) + (h.y - m.y) * (h.y - m.y)
        p = head
        do {
            if (p !== h && p.x - m.x > epsL && facesInside(p, m) &&
                inTriangle(m.x, m.y, bestX, m.y, h.x, h.y, p.x, p.y, epsA)
            ) {
                val tan = abs(p.y - m.y) / (p.x - m.x)
                val dist = (p.x - m.x) * (p.x - m.x) + (p.y - m.y) * (p.y - m.y)
                if (tan < bestTan || (tan == bestTan && dist < bestDist)) { best = p; bestTan = tan; bestDist = dist }
            }
            p = p.next
        } while (p !== head)
        return best
    }

    /** Whether the segment from [k] towards [m] starts on the inner (left) side of the ring at this copy of the vertex. */
    private fun facesInside(k: Node, m: Node): Boolean {
        val before = cross(k.prev, k, m) > 0
        val after = cross(k, k.next, m) > 0
        return if (cross(k.prev, k, k.next) >= 0) before && after else before || after
    }

    /** The copy of vertex [k] that has [m] on its inner side. */
    private fun copyFacing(k: Node, m: Node): Node {
        var p = k
        do { if (coincident(p, k, 0.0) && facesInside(p, m)) return p; p = p.next } while (p !== k)
        return k
    }

    private fun coincident(a: Node, b: Node, eps: Double): Boolean = abs(a.x - b.x) <= eps && abs(a.y - b.y) <= eps

    private fun isEar(b: Node, mode: Int, epsA: Double): Boolean {
        val a = b.prev
        val c = b.next
        val cr = cross(a, b, c)
        if (mode == 1) return abs(cr) <= epsA
        if (cr <= epsA) return false
        if (mode == 2) return true
        val minX = minOf(a.x, b.x, c.x); val maxX = maxOf(a.x, b.x, c.x)
        val minY = minOf(a.y, b.y, c.y); val maxY = maxOf(a.y, b.y, c.y)
        var q = c.next
        while (q !== a) {
            if (q.x >= minX && q.x <= maxX && q.y >= minY && q.y <= maxY &&
                !coincident(q, a, 0.0) && !coincident(q, b, 0.0) && !coincident(q, c, 0.0) &&
                inTriangle(a.x, a.y, b.x, b.y, c.x, c.y, q.x, q.y, epsA)
            ) return false
            q = q.next
        }
        return true
    }

    private fun earClip(head: Node, total: Int, epsA: Double): IntArray {
        val out = ArrayList<Int>((total - 2) * 3)
        var count = total
        var cur = head
        var mode = 0
        while (count > 3) {
            var p = cur
            var found: Node? = null
            for (i in 0 until count) {
                if (isEar(p, mode, epsA)) { found = p; break }
                p = p.next
            }
            if (found == null) {
                // Escalate: proper ears -> zero-area ears -> any convex vertex ignoring blockers.
                if (mode < 2) { mode++ ; continue }
                throw GeometryException("triangulation failed: no ear found with $count vertices left (self-intersecting input?)")
            }
            mode = 0
            val a = found.prev; val c = found.next
            out += a.idx; out += found.idx; out += c.idx
            a.next = c; c.prev = a
            cur = a
            count--
        }
        out += cur.prev.idx; out += cur.idx; out += cur.next.idx
        return out.toIntArray()
    }
}
