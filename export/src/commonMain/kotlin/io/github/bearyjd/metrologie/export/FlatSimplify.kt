package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Decimation of flat regions: a vertex whose whole one-ring is planar (every ring vertex within [tolMm] of the plane through the
 * vertex, normal = area-weighted mean of its triangles) is removed and the hole re-triangulated by ear clipping from the ring
 * vertices alone. No vertex is moved or invented; each single removal changes the surface by at most [tolMm] relative to the mesh
 * of that moment, but over several rounds removals can accumulate, so the total deviation from the input is NOT bounded by [tolMm]
 * (the test measures it on one case); curved and edge regions (where the one-ring is not planar) are untouched. Rounds remove vertices whose rings do not touch; stops when a round removes
 * little or at [maxRounds]. Winding is kept (ring order follows the incident triangles); a vertex is skipped if its ring is not a
 * single simple cycle, ear clipping fails, or a new diagonal would duplicate an existing edge (non-manifold). Pure Kotlin.
 * [onRound] is called after each round and [onTick] about every 4096 vertices within a round (either may throw to abort).
 */
internal object FlatSimplify {
    fun run(mesh: Mesh, tolMm: Double = 1e-3, maxRounds: Int = 64, onRound: ((Int) -> Unit)? = null, onTick: (() -> Unit)? = null): Mesh {
        val vx = mesh.vertices
        val nv = mesh.vertexCount
        var tris = mesh.triangles.copyOf()
        var nt = tris.size / 3
        val removed = BooleanArray(nv)
        for (round in 0 until maxRounds) {
            // CSR vertex -> incident triangle lists
            val start = IntArray(nv + 1)
            for (i in 0 until 3 * nt) start[tris[i] + 1]++
            for (i in 0 until nv) start[i + 1] += start[i]
            val fill = start.copyOf(nv)
            val inc = IntArray(3 * nt)
            for (t in 0 until nt) for (k in 0 until 3) inc[fill[tris[3 * t + k]]++] = t
            val dead = BooleanArray(nt)
            val locked = BooleanArray(nv)
            val added = ArrayList<Int>()
            var gone = 0
            for (v in 0 until nv) {
                if (v and 4095 == 0) onTick?.invoke()
                if (removed[v] || locked[v]) continue
                val s = start[v]; val e = start[v + 1]
                val deg = e - s
                if (deg < 3 || deg > 64) continue
                val ring = ringOf(tris, inc, s, e, v) ?: continue
                if (ring.any { locked[it] }) continue
                val n = planeNormal(vx, tris, inc, s, e) ?: continue
                if (!planar(vx, v, ring, n, tolMm)) continue
                val ears = earClip(vx, ring, n) ?: continue
                if (ears.any { (a, b) -> hasEdge(tris, inc, start, a, b) }) continue
                // commit
                for (i in s until e) dead[inc[i]] = true
                for (t in ears.tris) added += t
                removed[v] = true; locked[v] = true
                for (r in ring) locked[r] = true
                gone++
            }
            if (gone == 0) break
            val out = IntArray(3 * nt + added.size)
            var m = 0
            for (t in 0 until nt) if (!dead[t]) { out[m++] = tris[3 * t]; out[m++] = tris[3 * t + 1]; out[m++] = tris[3 * t + 2] }
            for (a in added) out[m++] = a
            tris = out.copyOf(m); nt = m / 3
            onRound?.invoke(round)
            if (gone < nv / 2000 + 1) break
        }
        // compact vertices
        val map = IntArray(nv) { -1 }
        var k = 0
        for (i in tris) if (map[i] < 0) map[i] = k++
        val nvOut = DoubleArray(3 * k)
        for (i in 0 until nv) if (map[i] >= 0) { nvOut[3 * map[i]] = vx[3 * i]; nvOut[3 * map[i] + 1] = vx[3 * i + 1]; nvOut[3 * map[i] + 2] = vx[3 * i + 2] }
        return Mesh(nvOut, IntArray(tris.size) { map[tris[it]] })
    }

    /** Ordered ring of neighbours around [v] (directed edges a->b of triangles v,a,b); null unless it is one simple cycle. */
    private fun ringOf(tris: IntArray, inc: IntArray, s: Int, e: Int, v: Int): IntArray? {
        val n = e - s
        val a = IntArray(n); val b = IntArray(n)
        for (i in 0 until n) {
            val t = inc[s + i]
            val p = tris[3 * t]; val q = tris[3 * t + 1]; val r = tris[3 * t + 2]
            when (v) { p -> { a[i] = q; b[i] = r }; q -> { a[i] = r; b[i] = p }; else -> { a[i] = p; b[i] = q } }
        }
        val ring = IntArray(n)
        ring[0] = a[0]
        var cur = b[0]
        for (step in 1 until n) {
            ring[step] = cur
            var nxt = -1
            for (i in 0 until n) if (a[i] == cur) { if (nxt >= 0) return null; nxt = b[i] }
            if (nxt < 0) return null
            cur = nxt
        }
        if (cur != ring[0]) return null
        for (i in 0 until n) for (j in i + 1 until n) if (ring[i] == ring[j]) return null
        return ring
    }

    /** Average unit normal of the incident triangles (area weighted); null if degenerate. */
    private fun planeNormal(vx: DoubleArray, tris: IntArray, inc: IntArray, s: Int, e: Int): DoubleArray? {
        var nx = 0.0; var ny = 0.0; var nz = 0.0
        for (i in s until e) {
            val t = inc[i]
            val a = 3 * tris[3 * t]; val b = 3 * tris[3 * t + 1]; val c = 3 * tris[3 * t + 2]
            val ux = vx[b] - vx[a]; val uy = vx[b + 1] - vx[a + 1]; val uz = vx[b + 2] - vx[a + 2]
            val wx = vx[c] - vx[a]; val wy = vx[c + 1] - vx[a + 1]; val wz = vx[c + 2] - vx[a + 2]
            nx += uy * wz - uz * wy; ny += uz * wx - ux * wz; nz += ux * wy - uy * wx
        }
        val l = sqrt(nx * nx + ny * ny + nz * nz)
        if (l < 1e-12) return null
        return doubleArrayOf(nx / l, ny / l, nz / l)
    }

    /** Every ring vertex lies within [tol] of the plane through [v] with normal [n], and every incident triangle is flat against it. */
    private fun planar(vx: DoubleArray, v: Int, ring: IntArray, n: DoubleArray, tol: Double): Boolean {
        val px = vx[3 * v]; val py = vx[3 * v + 1]; val pz = vx[3 * v + 2]
        for (r in ring) {
            val d = (vx[3 * r] - px) * n[0] + (vx[3 * r + 1] - py) * n[1] + (vx[3 * r + 2] - pz) * n[2]
            if (abs(d) > tol) return false
        }
        return true
    }

    private class Ears(val tris: IntArray, val diagonals: List<Pair<Int, Int>>) {
        fun any(p: (Pair<Int, Int>) -> Boolean): Boolean = diagonals.any(p)
    }

    /** Ear clipping of the planar ring (ring order is counter-clockwise about [n]); diagonals are the new edges. Null on failure. */
    private fun earClip(vx: DoubleArray, ring: IntArray, n: DoubleArray): Ears? {
        val idx = ring.toMutableList()
        val out = ArrayList<Int>(3 * (ring.size - 2))
        val diag = ArrayList<Pair<Int, Int>>()
        fun cross(a: Int, b: Int, c: Int): Double {
            val ux = vx[3 * b] - vx[3 * a]; val uy = vx[3 * b + 1] - vx[3 * a + 1]; val uz = vx[3 * b + 2] - vx[3 * a + 2]
            val wx = vx[3 * c] - vx[3 * a]; val wy = vx[3 * c + 1] - vx[3 * a + 1]; val wz = vx[3 * c + 2] - vx[3 * a + 2]
            return (uy * wz - uz * wy) * n[0] + (uz * wx - ux * wz) * n[1] + (ux * wy - uy * wx) * n[2]
        }
        var guard = 0
        while (idx.size > 3) {
            if (guard++ > ring.size * ring.size) return null
            var clipped = false
            for (i in idx.indices) {
                val a = idx[(i + idx.size - 1) % idx.size]; val b = idx[i]; val c = idx[(i + 1) % idx.size]
                if (cross(a, b, c) <= 1e-9) continue
                var inside = false
                for (o in idx) {
                    if (o == a || o == b || o == c) continue
                    if (cross(a, b, o) >= -1e-9 && cross(b, c, o) >= -1e-9 && cross(c, a, o) >= -1e-9) { inside = true; break }
                }
                if (inside) continue
                out += a; out += b; out += c
                diag += (a to c)
                idx.removeAt(i)
                clipped = true
                break
            }
            if (!clipped) return null
        }
        if (cross(idx[0], idx[1], idx[2]) <= 1e-9) return null
        out += idx[0]; out += idx[1]; out += idx[2]
        // the diagonals of the last ear are ring edges, only the clipped ones are new; ring edges are never listed
        return Ears(out.toIntArray(), diag.filter { (a, c) -> !isRingNeighbours(ring, a, c) })
    }

    private fun isRingNeighbours(ring: IntArray, a: Int, c: Int): Boolean {
        val i = ring.indexOf(a); val j = ring.indexOf(c)
        val d = abs(i - j)
        return d == 1 || d == ring.size - 1
    }

    /** Whether the edge a-b already exists in the mesh as of the round start. */
    private fun hasEdge(tris: IntArray, inc: IntArray, start: IntArray, a: Int, b: Int): Boolean {
        for (i in start[a] until start[a + 1]) {
            val t = inc[i]
            if (tris[3 * t] == b || tris[3 * t + 1] == b || tris[3 * t + 2] == b) return true
        }
        return false
    }
}
