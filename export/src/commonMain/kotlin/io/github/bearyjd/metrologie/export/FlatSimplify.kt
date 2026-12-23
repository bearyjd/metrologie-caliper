package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.time.TimeSource

/**
 * Decimation of flat regions: a vertex whose whole one-ring is planar (every ring vertex within [tolMm] of the plane through the
 * vertex, normal = area-weighted mean of its triangles) is removed and the hole re-triangulated by ear clipping from the ring
 * vertices alone, always clipping the ear with the shortest new diagonal first (no fans of long slivers from one corner). No vertex is moved or invented; each single removal changes the surface by at most [tolMm] relative to the mesh
 * of that moment, but over several rounds removals can accumulate, so the total deviation from the input is NOT bounded by [tolMm]
 * (the test measures it on one case); curved and edge regions (where the one-ring is not planar) are untouched. Each round removes vertices that are not neighbours of each other; stops when a round removes
 * little or at [maxRounds]. Winding is kept (ring order follows the incident triangles); a vertex is skipped if its ring is not a
 * single simple cycle, ear clipping fails, or a new diagonal would duplicate an existing edge (non-manifold). Pure Kotlin.
 *
 * Speed: whether a vertex can go depends only on its own one-ring (and on the edges its new diagonals would duplicate). Within a round any set of
 * vertices that are not neighbours of each other is removed (their holes are disjoint; ring vertices may be shared, and a new diagonal that another
 * removal of the round already made is refused), about three times as many per round as when rings had to be disjoint. After the first
 * round only vertices whose ring changed, or that were skipped for being a neighbour of a removed vertex, are looked at again; the
 * scratch arrays are reused (no boxing per vertex). A full re-scan of every vertex each round was the on-device cost (about 47 rounds).
 *
 * [onProgress] gets a monotone value in 0..1 (never 1 itself; an estimate of the share done, not a time) about every 4096 vertices; it may
 * throw to abort. If [budgetMs] of wall time is used up the loop stops where it is: the mesh is valid after every removal, so the
 * partly simplified mesh is returned (more triangles, same shape) rather than the unsimplified one. NOTE: the result then depends on how
 * fast the device is, so it is not reproducible across devices; [Stats.budgetHit] says whether it happened.
 */
internal object FlatSimplify {
    /** What a run did (for tests and the benchmark print). */
    class Stats { var rounds = 0; var removed = 0; var budgetHit = false; fun reset() { rounds = 0; removed = 0; budgetHit = false } }

    private const val MAX_DEGREE = 64
    /** No triangle with a doubled area (square mm) of this or less is made. */
    const val MIN_AREA2: Double = 1e-9
    /** The same for a mesh that must not get a triangle without area when its coordinates are rounded to 32 bits (4 to 8 millionths of a millimetre at the size of a phone), as an STL does. */
    const val MIN_AREA2_STL: Double = 1e-4

    private class Scratch {
        val a = IntArray(MAX_DEGREE); val b = IntArray(MAX_DEGREE); val ring = IntArray(MAX_DEGREE); val idx = IntArray(MAX_DEGREE)
        val pos = IntArray(MAX_DEGREE); val nrm = DoubleArray(3)
        val tri = IntArray(3 * MAX_DEGREE); var triN = 0
        val diag = IntArray(2 * MAX_DEGREE); var diagN = 0
    }

    private class IntList { var a = IntArray(1024); var n = 0
        fun add(x: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = x }
    }

    fun run(
        mesh: Mesh, tolMm: Double = 1e-3, maxRounds: Int = 64, budgetMs: Long = Long.MAX_VALUE,
        onProgress: ((Float) -> Unit)? = null, stats: Stats? = null, minArea2: Double = MIN_AREA2,
        elapsedMs: () -> Long = TimeSource.Monotonic.markNow().let { c -> { c.elapsedNow().inWholeMilliseconds } }, // injectable for tests
    ): Mesh {
        val vx = mesh.vertices
        val nv = mesh.vertexCount
        var tris = mesh.triangles.copyOf()
        var nt = tris.size / 3
        val removed = BooleanArray(nv)
        val dirty = BooleanArray(nv) { true }
        val stamp = IntArray(nv)
        val ringMark = IntArray(nv); var markStamp = 0
        var work = IntArray(nv) { it }; var workN = nv
        var next = IntList()
        val sc = Scratch()
        val added = IntList()
        val newEdges = LongSet()
        fun share(round: Int, within: Double): Float = (1.0 - 0.5.pow(round + within)).toFloat()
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
            added.n = 0
            newEdges.clear()
            var gone = 0
            var late = false
            next.n = 0
            for (w in 0 until workN) {
                if (w and 4095 == 0) {
                    onProgress?.invoke(share(round, w.toDouble() / workN))
                    if (budgetMs != Long.MAX_VALUE && elapsedMs() >= budgetMs) { late = true; break }
                }
                val v = work[w]
                if (stamp[v] == round + 1) continue // listed twice
                stamp[v] = round + 1
                if (!dirty[v] || removed[v]) continue
                if (locked[v]) { next.add(v); continue } // a neighbour of a removed vertex: its ring changed, look again next round
                val s = start[v]; val e = start[v + 1]
                val deg = e - s
                if (deg < 3 || deg > MAX_DEGREE) { dirty[v] = false; continue }
                if (!ringOf(tris, inc, s, e, v, sc, ringMark, ++markStamp)) { dirty[v] = false; continue }
                dirty[v] = false // decided on its current ring; only a change of the ring (or the lock above) makes it a candidate again
                if (!planeNormal(vx, tris, inc, s, e, sc.nrm)) continue
                val n = sc.nrm
                if (!planar(vx, v, sc.ring, deg, n, tolMm)) continue
                if (!earClip(vx, sc, deg, n, minArea2)) continue
                if (duplicatesEdge(tris, inc, start, sc, newEdges, nv)) { dirty[v] = true; next.add(v); continue }
                var i2 = 0
                while (i2 < sc.diagN) { newEdges.add(edgeKey(sc.diag[i2], sc.diag[i2 + 1], nv)); i2 += 2 }
                // commit
                for (i in s until e) dead[inc[i]] = true
                for (i in 0 until sc.triN) added.add(sc.tri[i])
                removed[v] = true; locked[v] = true
                for (i in 0 until deg) { val r = sc.ring[i]; locked[r] = true; dirty[r] = true; next.add(r) }
                gone++
            }
            if (gone > 0) {
                val out = IntArray(3 * nt + added.n)
                var m = 0
                for (t in 0 until nt) if (!dead[t]) { out[m++] = tris[3 * t]; out[m++] = tris[3 * t + 1]; out[m++] = tris[3 * t + 2] }
                for (i in 0 until added.n) out[m++] = added.a[i]
                tris = if (m == out.size) out else out.copyOf(m); nt = m / 3
            }
            if (stats != null) { stats.rounds = round + 1; stats.removed += gone }
            if (late) { stats?.budgetHit = true; break }
            val tmp = work; work = next.a; workN = next.n; next.a = tmp; next.n = 0
            if (gone == 0 || gone < nv / 2000 + 1) break
        }
        // compact vertices
        val map = IntArray(nv) { -1 }
        var k = 0
        for (i in tris) if (map[i] < 0) map[i] = k++
        val nvOut = DoubleArray(3 * k)
        for (i in 0 until nv) if (map[i] >= 0) { nvOut[3 * map[i]] = vx[3 * i]; nvOut[3 * map[i] + 1] = vx[3 * i + 1]; nvOut[3 * map[i] + 2] = vx[3 * i + 2] }
        return Mesh(nvOut, IntArray(tris.size) { map[tris[it]] })
    }

    /**
     * Ordered ring of neighbours around [v] (directed edges a->b of triangles v,a,b) into [sc].ring; false unless it is one simple cycle.
     * [mark] holds [stamp] at the ring vertices found so far (distinctness without a quadratic scan).
     */
    private fun ringOf(tris: IntArray, inc: IntArray, s: Int, e: Int, v: Int, sc: Scratch, mark: IntArray, stamp: Int): Boolean {
        val n = e - s
        val a = sc.a; val b = sc.b; val ring = sc.ring
        for (i in 0 until n) {
            val t = 3 * inc[s + i]
            val p = tris[t]; val q = tris[t + 1]; val r = tris[t + 2]
            if (p == v) { a[i] = q; b[i] = r } else if (q == v) { a[i] = r; b[i] = p } else { a[i] = p; b[i] = q }
        }
        ring[0] = a[0]; mark[a[0]] = stamp
        var cur = b[0]
        for (step in 1 until n) {
            if (mark[cur] == stamp) return false
            mark[cur] = stamp
            ring[step] = cur
            // taking the first match is enough: n distinct ring vertices each needing a triangle of their own among n triangles leaves no room for a second match
            var nxt = -1
            for (i in 0 until n) if (a[i] == cur) { nxt = b[i]; break }
            if (nxt < 0) return false
            cur = nxt
        }
        return cur == ring[0]
    }

    /** Average unit normal of the incident triangles (area weighted) into [out]; false if degenerate. */
    private fun planeNormal(vx: DoubleArray, tris: IntArray, inc: IntArray, s: Int, e: Int, out: DoubleArray): Boolean {
        var nx = 0.0; var ny = 0.0; var nz = 0.0
        for (i in s until e) {
            val t = 3 * inc[i]
            val a = 3 * tris[t]; val b = 3 * tris[t + 1]; val c = 3 * tris[t + 2]
            val ux = vx[b] - vx[a]; val uy = vx[b + 1] - vx[a + 1]; val uz = vx[b + 2] - vx[a + 2]
            val wx = vx[c] - vx[a]; val wy = vx[c + 1] - vx[a + 1]; val wz = vx[c + 2] - vx[a + 2]
            nx += uy * wz - uz * wy; ny += uz * wx - ux * wz; nz += ux * wy - uy * wx
        }
        val l = sqrt(nx * nx + ny * ny + nz * nz)
        if (l < 1e-12) return false
        out[0] = nx / l; out[1] = ny / l; out[2] = nz / l
        return true
    }

    /** Every ring vertex lies within [tol] of the plane through [v] with normal [n]. */
    private fun planar(vx: DoubleArray, v: Int, ring: IntArray, m: Int, n: DoubleArray, tol: Double): Boolean {
        val px = vx[3 * v]; val py = vx[3 * v + 1]; val pz = vx[3 * v + 2]
        for (i in 0 until m) {
            val r = ring[i]
            val d = (vx[3 * r] - px) * n[0] + (vx[3 * r + 1] - py) * n[1] + (vx[3 * r + 2] - pz) * n[2]
            if (abs(d) > tol) return false
        }
        return true
    }

    private fun cross(vx: DoubleArray, n: DoubleArray, a: Int, b: Int, c: Int): Double {
        val ux = vx[3 * b] - vx[3 * a]; val uy = vx[3 * b + 1] - vx[3 * a + 1]; val uz = vx[3 * b + 2] - vx[3 * a + 2]
        val wx = vx[3 * c] - vx[3 * a]; val wy = vx[3 * c + 1] - vx[3 * a + 1]; val wz = vx[3 * c + 2] - vx[3 * a + 2]
        return (uy * wz - uz * wy) * n[0] + (uz * wx - ux * wz) * n[1] + (ux * wy - uy * wx) * n[2]
    }

    private fun dist2(vx: DoubleArray, a: Int, b: Int): Double {
        val x = vx[3 * a] - vx[3 * b]; val y = vx[3 * a + 1] - vx[3 * b + 1]; val z = vx[3 * a + 2] - vx[3 * b + 2]
        return x * x + y * y + z * z
    }

    /**
     * Ear clipping of the planar ring in [sc].ring (counter-clockwise about [n]) into [sc].tri; the new edges go to [sc].diag. Of the valid
     * ears the one with the shortest new diagonal is clipped first (cheap, and it avoids the fan of long slivers that clipping the first ear
     * each time gives). False on failure.
     */
    private fun earClip(vx: DoubleArray, sc: Scratch, m: Int, n: DoubleArray, minArea2: Double): Boolean {
        val idx = sc.idx; val ring = sc.ring
        val pos = sc.pos
        for (i in 0 until m) { idx[i] = ring[i]; pos[i] = i }
        var size = m
        sc.triN = 0; sc.diagN = 0
        // A ring without a reflex or flat corner is convex: every corner is an ear and no vertex can lie inside another's ear, so the
        // point-in-triangle scan is skipped (the common case for a vertex in the middle of a flat face); clipping an ear keeps it convex.
        var convex = true
        for (i in 0 until m) if (cross(vx, n, idx[if (i == 0) m - 1 else i - 1], idx[i], idx[if (i + 1 == m) 0 else i + 1]) <= minArea2) { convex = false; break }
        while (size > 3) {
            var best = -1; var bestLen = Double.MAX_VALUE
            for (i in 0 until size) {
                val a = idx[if (i == 0) size - 1 else i - 1]; val b = idx[i]; val c = idx[if (i + 1 == size) 0 else i + 1]
                val len = dist2(vx, a, c)
                if (len >= bestLen) continue
                if (!convex) {
                    if (cross(vx, n, a, b, c) <= minArea2) continue
                    var inside = false
                    for (j in 0 until size) {
                        val o = idx[j]
                        if (o == a || o == b || o == c) continue
                        if (cross(vx, n, a, b, o) >= -1e-9 && cross(vx, n, b, c, o) >= -1e-9 && cross(vx, n, c, a, o) >= -1e-9) { inside = true; break }
                    }
                    if (inside) continue
                }
                best = i; bestLen = len
            }
            if (best < 0) return false
            val a = idx[if (best == 0) size - 1 else best - 1]; val b = idx[best]; val c = idx[if (best + 1 == size) 0 else best + 1]
            sc.tri[sc.triN++] = a; sc.tri[sc.triN++] = b; sc.tri[sc.triN++] = c
            // a diagonal a-c that is a ring edge is not new; the clipped ones otherwise are
            val pd = pos[if (best == 0) size - 1 else best - 1] - pos[if (best + 1 == size) 0 else best + 1]
            if (pd != 1 && pd != -1 && pd != m - 1 && pd != 1 - m) { sc.diag[sc.diagN++] = a; sc.diag[sc.diagN++] = c }
            for (i in best until size - 1) { idx[i] = idx[i + 1]; pos[i] = pos[i + 1] }
            size--
        }
        if (cross(vx, n, idx[0], idx[1], idx[2]) <= minArea2) return false
        sc.tri[sc.triN++] = idx[0]; sc.tri[sc.triN++] = idx[1]; sc.tri[sc.triN++] = idx[2]
        return true
    }

    private fun edgeKey(a: Int, b: Int, nv: Int): Long = if (a < b) a.toLong() * nv + b else b.toLong() * nv + a

    /** Whether a new diagonal already exists as an edge at the round start, or was added as a diagonal by another removal of this round. */
    private fun duplicatesEdge(tris: IntArray, inc: IntArray, start: IntArray, sc: Scratch, newEdges: LongSet, nv: Int): Boolean {
        var i = 0
        while (i < sc.diagN) {
            if (hasEdge(tris, inc, start, sc.diag[i], sc.diag[i + 1]) || newEdges.contains(edgeKey(sc.diag[i], sc.diag[i + 1], nv))) return true
            i += 2
        }
        return false
    }

    /** Open-addressing set of non-negative longs without boxing. */
    private class LongSet {
        private var keys = LongArray(1 shl 12) { -1L }
        private var n = 0
        fun clear() { if (n > 0) { keys.fill(-1L); n = 0 } }
        private fun slot(k: Long, mask: Int): Int { var h = (k * -7046029254386353131L); h = h xor (h ushr 32); return h.toInt() and mask }
        fun contains(k: Long): Boolean {
            val mask = keys.size - 1
            var i = slot(k, mask)
            while (keys[i] != -1L) { if (keys[i] == k) return true; i = (i + 1) and mask }
            return false
        }
        fun add(k: Long) {
            if (2 * (n + 1) > keys.size) grow()
            val mask = keys.size - 1
            var i = slot(k, mask)
            while (keys[i] != -1L) { if (keys[i] == k) return; i = (i + 1) and mask }
            keys[i] = k; n++
        }
        private fun grow() {
            val old = keys
            keys = LongArray(old.size * 2) { -1L }; n = 0
            for (k in old) if (k != -1L) add(k)
        }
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
