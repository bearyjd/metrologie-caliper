package io.github.bearyjd.metrologie.geometry

import kotlin.math.abs

/**
 * Indexed triangle mesh in millimetres. Counter-clockwise triangles (seen from outside) have outward normals.
 * [vertices] is x,y,z flat; [triangles] is a,b,c flat.
 */
public class Mesh(public val vertices: DoubleArray, public val triangles: IntArray) {
    init {
        require(vertices.size % 3 == 0 && triangles.size % 3 == 0) { "bad mesh array sizes" }
        require(triangles.all { it in 0 until vertices.size / 3 }) { "triangle index out of range" }
    }

    public val vertexCount: Int get() = vertices.size / 3
    public val triangleCount: Int get() = triangles.size / 3

    public fun vertex(i: Int): Vec3 = Vec3(vertices[3 * i], vertices[3 * i + 1], vertices[3 * i + 2])
    public fun triangle(t: Int): Triple<Int, Int, Int> = Triple(triangles[3 * t], triangles[3 * t + 1], triangles[3 * t + 2])

    /** Triangle unit normal (zero vector for degenerate triangles). */
    public fun normal(t: Int): Vec3 {
        val (a, b, c) = triangle(t)
        return ((vertex(b) - vertex(a)) cross (vertex(c) - vertex(a))).normalized()
    }

    public fun bounds(): Bounds3 {
        var mnx = Double.POSITIVE_INFINITY; var mny = mnx; var mnz = mnx
        var mxx = Double.NEGATIVE_INFINITY; var mxy = mxx; var mxz = mxx
        for (i in 0 until vertexCount) {
            val x = vertices[3 * i]; val y = vertices[3 * i + 1]; val z = vertices[3 * i + 2]
            if (x < mnx) mnx = x; if (x > mxx) mxx = x
            if (y < mny) mny = y; if (y > mxy) mxy = y
            if (z < mnz) mnz = z; if (z > mxz) mxz = z
        }
        return Bounds3(Vec3(mnx, mny, mnz), Vec3(mxx, mxy, mxz))
    }

    /** Signed volume (divergence theorem); positive for a closed mesh with outward (counter-clockwise) winding. */
    public fun signedVolume(): Double {
        var v = 0.0
        for (t in 0 until triangleCount) {
            val (a, b, c) = triangle(t)
            v += vertex(a) dot (vertex(b) cross vertex(c))
        }
        return v / 6.0
    }

    /** Total surface area. */
    public fun surfaceArea(): Double {
        var s = 0.0
        for (t in 0 until triangleCount) {
            val (a, b, c) = triangle(t)
            s += ((vertex(b) - vertex(a)) cross (vertex(c) - vertex(a))).length / 2
        }
        return s
    }

    /** Checks closure, orientation and manifoldness. See [MeshReport]. */
    public fun validate(): MeshReport {
        // Primitive arrays throughout: a printable phone case has over two million directed edges.
        val problems = ArrayList<String>()
        fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()
        var degenerate = 0
        var edgeCount = 0
        val edges = LongArray(triangles.size)
        for (t in 0 until triangleCount) {
            val (a, b, c) = triangle(t)
            if (a == b || b == c || a == c) { degenerate++; continue }
            if (abs(((vertex(b) - vertex(a)) cross (vertex(c) - vertex(a))).length) <= 1e-12) degenerate++
            edges[edgeCount++] = key(a, b); edges[edgeCount++] = key(b, c); edges[edgeCount++] = key(c, a)
        }
        edges.sort(0, edgeCount)
        fun used(wanted: Long): Boolean {
            var low = 0
            var high = edgeCount - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (edges[mid] < wanted) low = mid + 1 else if (edges[mid] > wanted) high = mid - 1 else return true
            }
            return false
        }
        var repeated = 0
        var open = 0
        for (i in 0 until edgeCount) {
            val k = edges[i]
            if (i > 0 && edges[i - 1] == k) { if (i == 1 || edges[i - 2] != k) repeated++; continue }
            if (!used(key((k and 0xffffffffL).toInt(), (k shr 32).toInt()))) open++
        }
        if (repeated > 0) problems += "$repeated directed edge(s) used more than once (inconsistent winding or non-manifold edge)"
        if (open > 0) problems += "$open edge(s) without an opposite edge (mesh is not closed)"
        val badVertices = if (repeated == 0 && open == 0) countBrokenFans() else 0
        if (badVertices > 0) problems += "$badVertices vertex fan(s) are not a single cycle (non-manifold vertex)"
        val vol = signedVolume()
        if (vol <= 0.0) problems += "signed volume ${vol} is not positive (inward winding or empty)"
        if (degenerate > 0) problems += "$degenerate degenerate triangle(s)"
        return MeshReport(
            watertight = open == 0, consistentWinding = repeated == 0, manifold = repeated == 0 && open == 0 && badVertices == 0,
            volume = vol, degenerateTriangles = degenerate, problems = problems,
        )
    }

    /** Vertices whose triangles do not form one cycle around them. Only meaningful for a closed, consistently wound mesh. */
    private fun countBrokenFans(): Int {
        fun proper(t: Int): Boolean { val (a, b, c) = triangle(t); return a != b && b != c && a != c }
        // For each vertex v, the (from, to) pair of every triangle edge path from -> v -> to, grouped by v.
        val start = IntArray(vertexCount + 1)
        for (t in 0 until triangleCount) if (proper(t)) for (i in 0 until 3) start[triangles[t * 3 + i] + 1]++
        for (v in 0 until vertexCount) start[v + 1] += start[v]
        val next = start.copyOf()
        val from = IntArray(start[vertexCount])
        val to = IntArray(start[vertexCount])
        for (t in 0 until triangleCount) if (proper(t)) for (i in 0 until 3) {
            val slot = next[triangles[t * 3 + i]]++
            from[slot] = triangles[t * 3 + (i + 2) % 3]
            to[slot] = triangles[t * 3 + (i + 1) % 3]
        }
        var broken = 0
        for (v in 0 until vertexCount) {
            val first = start[v]
            val size = start[v + 1] - first
            if (size == 0) continue
            var current = first
            var steps = 0
            do {
                var found = -1
                for (j in first until start[v + 1]) if (from[j] == to[current]) { found = j; break }
                if (found < 0) break
                current = found
                steps++
            } while (current != first && steps <= size)
            if (steps != size || current != first) broken++
        }
        return broken
    }
}

/**
 * Result of [Mesh.validate]. [valid] means closed, consistently wound, manifold with positive volume and no
 * degenerate triangles. [problems] lists every failure in words.
 */
public data class MeshReport(
    val watertight: Boolean,
    val consistentWinding: Boolean,
    val manifold: Boolean,
    val volume: Double,
    val degenerateTriangles: Int,
    val problems: List<String>,
) {
    public val valid: Boolean get() = problems.isEmpty()
}
