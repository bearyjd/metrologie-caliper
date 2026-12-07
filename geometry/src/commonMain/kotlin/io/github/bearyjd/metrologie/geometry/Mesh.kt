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
        val problems = ArrayList<String>()
        val directed = HashMap<Long, Int>()
        fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()
        var degenerate = 0
        for (t in 0 until triangleCount) {
            val (a, b, c) = triangle(t)
            if (a == b || b == c || a == c) { degenerate++; continue }
            if (abs(((vertex(b) - vertex(a)) cross (vertex(c) - vertex(a))).length) <= 1e-12) degenerate++
            for ((u, w) in listOf(a to b, b to c, c to a)) directed[key(u, w)] = (directed[key(u, w)] ?: 0) + 1
        }
        val repeated = directed.count { it.value > 1 }
        if (repeated > 0) problems += "$repeated directed edge(s) used more than once (inconsistent winding or non-manifold edge)"
        var open = 0
        for ((k, _) in directed) {
            val a = (k shr 32).toInt(); val b = (k and 0xffffffffL).toInt()
            if (!directed.containsKey(key(b, a))) open++
        }
        if (open > 0) problems += "$open edge(s) without an opposite edge (mesh is not closed)"
        // Vertex fans: triangles around each vertex must form one cycle.
        var badVertices = 0
        if (repeated == 0 && open == 0) {
            val incoming = HashMap<Int, ArrayList<IntArray>>() // vertex -> [src, dst] pairs of triangle edges (src -> v -> dst)
            for (t in 0 until triangleCount) {
                val (a, b, c) = triangle(t)
                if (a == b || b == c || a == c) continue
                for ((p, v, n) in listOf(Triple(c, a, b), Triple(a, b, c), Triple(b, c, a))) incoming.getOrPut(v) { ArrayList() }.add(intArrayOf(p, n))
            }
            for ((_, fan) in incoming) {
                val bySrc = fan.associateBy { it[0] }
                var cur = fan[0]
                var steps = 0
                do { cur = bySrc[cur[1]] ?: break; steps++ } while (cur !== fan[0] && steps <= fan.size)
                if (steps != fan.size || cur !== fan[0]) badVertices++
            }
            if (badVertices > 0) problems += "$badVertices vertex fan(s) are not a single cycle (non-manifold vertex)"
        }
        val vol = signedVolume()
        if (vol <= 0.0) problems += "signed volume ${vol} is not positive (inward winding or empty)"
        if (degenerate > 0) problems += "$degenerate degenerate triangle(s)"
        return MeshReport(
            watertight = open == 0, consistentWinding = repeated == 0, manifold = repeated == 0 && open == 0 && badVertices == 0,
            volume = vol, degenerateTriangles = degenerate, problems = problems,
        )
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
