package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Phone case as a triangle mesh built on the device (no OpenSCAD needed): the case is a signed-distance field (rounded-rectangle
 * shell minus pocket, screen opening and cut-outs) turned into a surface with naive surface nets. Resolution [stepMm] limits
 * detail: sharp inner edges are rounded by about one step. Coordinates match the OpenSCAD script: back on z = 0, corner at the origin.
 * HYPOTHESIS: [stepMm] = 0.3 is fine for FDM; not checked on a print.
 */
public object CaseMesh {
    /** Smallest distance from zero of a sample, as a share of the grid step. */
    private const val SAMPLE_CLEARANCE = 0.01

    /**
     * The most grid points one mesh may sample: two arrays of this length are allocated before the mesh. HYPOTHESIS: the
     * value leaves room on a phone's heap; not checked on a device.
     */
    internal const val MAX_SAMPLES: Long = 15_000_000L

    /**
     * The most vertices one mesh may have. A wide, flat part has few grid points and a large surface, and runs out of memory
     * in the mesh and its check. HYPOTHESIS: measured on a desktop JVM only, not on a device.
     */
    internal const val MAX_VERTICES: Int = 600_000

    private class Box(val x0: Double, val x1: Double, val y0: Double, val y1: Double, val z0: Double, val z1: Double) {
        fun sdf(x: Double, y: Double, z: Double): Double {
            val dx = abs(x - (x0 + x1) / 2) - (x1 - x0) / 2; val dy = abs(y - (y0 + y1) / 2) - (y1 - y0) / 2; val dz = abs(z - (z0 + z1) / 2) - (z1 - z0) / 2
            val ox = max(dx, 0.0); val oy = max(dy, 0.0); val oz = max(dz, 0.0)
            return sqrt(ox * ox + oy * oy + oz * oz) + min(max(dx, max(dy, dz)), 0.0)
        }
    }

    internal fun rrect(px: Double, py: Double, cx: Double, cy: Double, w: Double, h: Double, r: Double): Double {
        val rr = max(0.01, min(r, min(w, h) / 2 - 0.01))
        val qx = abs(px - cx) - (w / 2 - rr); val qy = abs(py - cy) - (h / 2 - rr)
        val ox = max(qx, 0.0); val oy = max(qy, 0.0)
        return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0.0) - rr
    }

    internal fun slab(d2: Double, z: Double, z0: Double, z1: Double): Double = max(d2, max(z0 - z, z - z1))

    public fun build(
        lengthMm: Double, widthMm: Double, thicknessMm: Double, sketch: CaseSketch? = null, stepMm: Double = 0.3,
        profile: FitProfile? = null,
    ): Mesh {
        require(lengthMm > 0 && widthMm > 0 && thicknessMm > 0 && stepMm >= 0.1) { "sizes must be positive, step at least 0.1 mm" }
        sketch?.problems(lengthMm, widthMm)?.takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
        val (fit, wall, lip) = CaseDesign.sizes(profile); val lipT = CaseDesign.LIP_T
        val corner = sketch?.cornerRadiusMm ?: CaseDesign.DEFAULT_CORNER
        val cavL = lengthMm + 2 * fit; val cavW = widthMm + 2 * fit
        val outL = cavL + 2 * wall; val outW = cavW + 2 * wall
        val totalH = wall + thicknessMm + 2 * fit + lipT
        val cx = outL / 2; val cy = outW / 2
        val m = CaseDesign.CUT_MARGIN
        val cuts = ArrayList<Box>()
        sketch?.cutouts?.forEach { c ->
            val xa = cx - c.x1 - m; val xb = cx - c.x0 + m; val ya = cy - c.y1 - m; val yb = cy - c.y0 + m
            // A side notch goes through the wall and through the lip, whichever reaches further.
            val depth = wall + max(fit + 1, lip + 0.5)
            cuts += when (c.side(lengthMm, widthMm)) {
                CutSide.BACK -> Box(xa, xb, ya, yb, -1.0, wall + 1)
                CutSide.HIGH_X -> Box(outL - depth, outL + 1, ya, yb, wall, wall + totalH)
                CutSide.LOW_X -> Box(-1.0, depth, ya, yb, wall, wall + totalH)
                CutSide.HIGH_Y -> Box(xa, xb, outW - depth, outW + 1, wall, wall + totalH)
                CutSide.LOW_Y -> Box(xa, xb, -1.0, depth, wall, wall + totalH)
            }
        }
        val fn = { x: Double, y: Double, z: Double ->
            var d = slab(rrect(x, y, cx, cy, outL, outW, corner + fit + wall), z, 0.0, totalH)
            d = max(d, -slab(rrect(x, y, cx, cy, cavL, cavW, corner + fit), z, wall, wall + thicknessMm + 2 * fit))
            d = max(d, -slab(rrect(x, y, cx, cy, cavL - 2 * lip, cavW - 2 * lip, max(0.01, corner + fit - lip)), z, wall - 0.01, totalH + 1))
            for (b in cuts) d = max(d, -b.sdf(x, y, z))
            d
        }
        return surfaceNets(fn, -2 * stepMm, -2 * stepMm, -2 * stepMm, outL + 2 * stepMm, outW + 2 * stepMm, totalH + 2 * stepMm, stepMm)
    }

    /** Naive surface nets on [f] (negative inside) over the box from (x0,y0,z0) to (x1,y1,z1); the surface must not touch the box faces. */
    internal fun surfaceNets(f: (Double, Double, Double) -> Double, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, h: Double): Mesh {
        // Counted in floating point, before any conversion or allocation can overflow.
        val samples = (floor((x1 - x0) / h) + 2) * (floor((y1 - y0) / h) + 2) * (floor((z1 - z0) / h) + 2)
        if (!(samples <= MAX_SAMPLES)) throw MeshTooLarge(
            "at this size it needs ${ceil(samples / 1e6).toLong()} million grid samples, more than the ${MAX_SAMPLES / 1_000_000} million that the app builds",
        )
        val nx = ((x1 - x0) / h).toInt() + 2; val ny = ((y1 - y0) / h).toInt() + 2; val nz = ((z1 - z0) / h).toInt() + 2
        val v = FloatArray(nx * ny * nz)
        fun idx(i: Int, j: Int, k: Int) = (k * ny + j) * nx + i
        // A sample on (or next to) the surface would put the vertices of neighbouring cells on the same grid point, which
        // gives zero-area triangles. Keeping every sample this far from zero moves the surface by at most this much.
        val clear = (SAMPLE_CLEARANCE * h).toFloat()
        for (k in 0 until nz) for (j in 0 until ny) for (i in 0 until nx) {
            val d = f(x0 + i * h, y0 + j * h, z0 + k * h).toFloat()
            v[idx(i, j, k)] = if (abs(d) >= clear) d else if (d < 0f) -clear else clear
        }
        val cell = IntArray((nx - 1) * (ny - 1) * (nz - 1)) { -1 }
        fun cidx(i: Int, j: Int, k: Int) = (k * (ny - 1) + j) * (nx - 1) + i
        // Primitive arrays: boxed lists of a large case take a few times the memory of the mesh itself.
        var verts = DoubleArray(3 * 4096)
        val corners = arrayOf(intArrayOf(0, 0, 0), intArrayOf(1, 0, 0), intArrayOf(0, 1, 0), intArrayOf(1, 1, 0), intArrayOf(0, 0, 1), intArrayOf(1, 0, 1), intArrayOf(0, 1, 1), intArrayOf(1, 1, 1))
        val edges = arrayOf(0 to 1, 2 to 3, 4 to 5, 6 to 7, 0 to 2, 1 to 3, 4 to 6, 5 to 7, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
        var count = 0
        for (k in 0 until nz - 1) for (j in 0 until ny - 1) for (i in 0 until nx - 1) {
            var mask = 0
            for (c in 0 until 8) { val q = corners[c]; if (v[idx(i + q[0], j + q[1], k + q[2])] < 0f) mask = mask or (1 shl c) }
            if (mask == 0 || mask == 255) continue
            var sx = 0.0; var sy = 0.0; var sz = 0.0; var n = 0
            for ((a, b) in edges) {
                val ia = (mask shr a) and 1; val ib = (mask shr b) and 1
                if (ia == ib) continue
                val qa = corners[a]; val qb = corners[b]
                val da = v[idx(i + qa[0], j + qa[1], k + qa[2])].toDouble(); val db = v[idx(i + qb[0], j + qb[1], k + qb[2])].toDouble()
                val t = da / (da - db)
                sx += (qa[0] + t * (qb[0] - qa[0])); sy += (qa[1] + t * (qb[1] - qa[1])); sz += (qa[2] + t * (qb[2] - qa[2])); n++
            }
            if (count == MAX_VERTICES) throw MeshTooLarge("its surface needs more than the $MAX_VERTICES mesh points that the app builds")
            if (3 * count == verts.size) verts = verts.copyOf(2 * verts.size)
            verts[3 * count] = x0 + (i + sx / n) * h; verts[3 * count + 1] = y0 + (j + sy / n) * h; verts[3 * count + 2] = z0 + (k + sz / n) * h
            cell[cidx(i, j, k)] = count++
        }
        var tris = IntArray(6 * 4096)
        var used = 0
        fun quad(a: Int, b: Int, c: Int, d: Int, forward: Boolean) {
            if (a < 0 || b < 0 || c < 0 || d < 0) return
            if (used == tris.size) tris = tris.copyOf(2 * tris.size)
            tris[used] = a; tris[used + 1] = if (forward) b else d; tris[used + 2] = c
            tris[used + 3] = a; tris[used + 4] = c; tris[used + 5] = if (forward) d else b
            used += 6
        }
        for (k in 1 until nz - 1) for (j in 1 until ny - 1) for (i in 1 until nx - 1) {
            val p = v[idx(i, j, k)] < 0f
            if (p != (v[idx(i + 1, j, k)] < 0f)) quad(cell[cidx(i, j - 1, k - 1)], cell[cidx(i, j, k - 1)], cell[cidx(i, j, k)], cell[cidx(i, j - 1, k)], p)
            if (p != (v[idx(i, j + 1, k)] < 0f)) quad(cell[cidx(i - 1, j, k - 1)], cell[cidx(i - 1, j, k)], cell[cidx(i, j, k)], cell[cidx(i, j, k - 1)], p)
            if (p != (v[idx(i, j, k + 1)] < 0f)) quad(cell[cidx(i - 1, j - 1, k)], cell[cidx(i, j - 1, k)], cell[cidx(i, j, k)], cell[cidx(i - 1, j, k)], p)
        }
        return Mesh(verts.copyOf(3 * count), tris.copyOf(used))
    }
}

/** A mesh larger than [CaseMesh.MAX_SAMPLES] or [CaseMesh.MAX_VERTICES] allows; thrown as soon as that is known. */
internal class MeshTooLarge(private val why: String) : IllegalArgumentException(why) {
    fun reason(what: String): String = "the $what mesh was left out: $why"
}
