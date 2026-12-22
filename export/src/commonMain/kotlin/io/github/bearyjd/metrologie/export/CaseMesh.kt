package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Design constants of the phone case. ASSUMED, not measured. Shared by the OpenSCAD script and the on-device mesh so both describe the same case. */
public object CaseDesign {
    public const val FIT: Double = 0.3
    public const val WALL: Double = 1.6
    public const val LIP: Double = 0.8
    public const val LIP_T: Double = 1.2
    public const val DEFAULT_CORNER: Double = 8.0
    public const val CUT_MARGIN: Double = 1.0

    /**
     * ASSUMED, not verified by a print (ADR-0017): room left around an attached plug on every side and past its end, on top of the typed
     * protrusion. Chosen as twice [FIT]: the plug sits on a phone that already has [FIT] of play in its pocket, and the case is printed
     * with FDM tolerances of a few tenths of a millimetre. A test print decides the real value.
     */
    public const val BUMP_CLEARANCE: Double = 0.6

    /**
     * Outline case only: radius given to the corners that the three offsets of the outline would leave sharp (reflex corners of the outer
     * shape and the pocket, convex corners of the top opening). Not a fit value: it is 1.5 times the 0.3 mm mesh step, chosen so that no
     * part of the case is narrower than the mesher can turn into a closed surface. ASSUMED sufficient; DEMONSTRATED only on the made-up
     * outlines of the tests, not proved.
     */
    public const val OUTLINE_ROUND: Double = 0.45
}

/**
 * Phone case as a triangle mesh built on the device (no OpenSCAD needed): the case is a signed-distance field (rounded-rectangle
 * shell minus pocket, screen opening and cut-outs) turned into a surface with surface nets. Resolution [stepMm] limits
 * detail; a cell with a sharp edge or corner in it gets its vertex on that edge ([Extract.sharpen]). Without that every edge was cut
 * off by up to a step, which took 0.14 to 0.38 % off the volume (found by the export check, E6-6; the limit of AC-14 is 0.1 %). Coordinates match the OpenSCAD script: back on z = 0, corner at the origin.
 * [onProgress] gets a monotone 0..1 and may throw to abort: with [simplify] the field sampling covers 0 to [SIMPLIFY_START], the simplification stage
 * [SIMPLIFY_START] to just under 1 (an estimate of the share done, not a time), and 1 is sent once when the mesh is complete; without it sampling covers 0..1.
 * [keepEdges] = false gives the edges cut off as before E6-6 (reference for tests).
 * [prune] = false samples every grid point (reference for tests). [simplifyBudgetMs] caps the wall time of the simplification: when it runs out the
 * partly simplified mesh (same shape, more triangles) is returned.
 * [stats], when given, is filled in by the simplification; [FlatSimplify.Stats.budgetHit] tells the caller the file is a partly simplified, non-reproducible variant.
 * [simplify] (default on) then removes vertices inside flat regions ([FlatSimplify], flat to 1e-3 mm, nothing moved); false gives the raw surface-nets mesh (reference for tests).
 * HYPOTHESIS: [stepMm] = 0.3 is fine for FDM; not checked on a print.
 */
public object CaseMesh {
    /** Progress value at which field sampling ends and the simplification stage begins (see [build]); the UI uses it to name the stage. */
    public const val SIMPLIFY_START: Float = 0.5f
    private const val SIMPLIFY_DONE: Float = 0.99f
    /** Wall-time cap of the simplification stage; a phone is much slower than the JVM it was first timed on, so this is a safety net, not a target. */
    public const val SIMPLIFY_BUDGET_MS: Long = 12_000

    /** Field sampler as a fun interface so the three doubles and the result are not boxed per sample (a plain lambda type boxes them). */
    internal fun interface Sdf { fun at(x: Double, y: Double, z: Double): Double }

    private class Box(val x0: Double, val x1: Double, val y0: Double, val y1: Double, val z0: Double, val z1: Double) {
        fun sdf(x: Double, y: Double, z: Double): Double {
            val dx = abs(x - (x0 + x1) / 2) - (x1 - x0) / 2; val dy = abs(y - (y0 + y1) / 2) - (y1 - y0) / 2; val dz = abs(z - (z0 + z1) / 2) - (z1 - z0) / 2
            val ox = max(dx, 0.0); val oy = max(dy, 0.0); val oz = max(dz, 0.0)
            return sqrt(ox * ox + oy * oy + oz * oz) + min(max(dx, max(dy, dz)), 0.0)
        }
    }

    private fun rrect(px: Double, py: Double, cx: Double, cy: Double, w: Double, h: Double, r: Double): Double {
        val rr = max(0.01, min(r, min(w, h) / 2 - 0.01))
        val qx = abs(px - cx) - (w / 2 - rr); val qy = abs(py - cy) - (h / 2 - rr)
        val ox = max(qx, 0.0); val oy = max(qy, 0.0)
        return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0.0) - rr
    }

    private fun slab(d2: Double, z: Double, z0: Double, z1: Double): Double = max(d2, max(z0 - z, z - z1))

    internal fun build(lengthMm: Double, widthMm: Double, thicknessMm: Double, sketch: CaseSketch? = null, stepMm: Double = 0.3, onProgress: ((Float) -> Unit)? = null, prune: Boolean = true, simplify: Boolean = true, simplifyBudgetMs: Long = SIMPLIFY_BUDGET_MS, stats: FlatSimplify.Stats? = null, keepEdges: Boolean = true): Mesh {
        require(lengthMm > 0 && widthMm > 0 && thicknessMm > 0 && stepMm >= 0.1) { "sizes must be positive, step at least 0.1 mm" }
        sketch?.problems(lengthMm, widthMm)?.takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
        val fit = CaseDesign.FIT; val wall = CaseDesign.WALL; val lip = CaseDesign.LIP; val lipT = CaseDesign.LIP_T
        val corner = sketch?.cornerRadiusMm ?: CaseDesign.DEFAULT_CORNER
        val cavL = lengthMm + 2 * fit; val cavW = widthMm + 2 * fit
        val outL = cavL + 2 * wall; val outW = cavW + 2 * wall
        val totalH = wall + thicknessMm + 2 * fit + lipT
        val cx = outL / 2; val cy = outW / 2
        val m = CaseDesign.CUT_MARGIN
        val cuts = ArrayList<Box>()
        sketch?.cutouts?.forEach { c ->
            val xa = cx - c.x1 - m; val xb = cx - c.x0 + m; val ya = cy - c.y1 - m; val yb = cy - c.y0 + m
            if (c.role == CutoutRole.CAMERA) cuts += Box(xa, xb, ya, yb, -1.0, wall + 1)
            else {
                val mx = (c.x0 + c.x1) / 2; val my = (c.y0 + c.y1) / 2
                val dLeft = mx + lengthMm / 2; val dRight = lengthMm / 2 - mx; val dTop = my + widthMm / 2; val dBottom = widthMm / 2 - my
                val depth = wall + fit + 1
                when (minOf(dLeft, dRight, dTop, dBottom)) {
                    dLeft -> cuts += Box(outL - depth, outL + 1, ya, yb, wall, wall + totalH)
                    dRight -> cuts += Box(-1.0, depth, ya, yb, wall, wall + totalH)
                    dTop -> cuts += Box(xa, xb, outW - depth, outW + 1, wall, wall + totalH)
                    else -> cuts += Box(xa, xb, -1.0, depth, wall, wall + totalH)
                }
            }
        }
        // Bump-outs (ADR-0017, EDGE): a bulge box added to the outer shape and a pocket box added to the cavity, in the side wall nearest the footprint.
        // The bulge ends exactly protrusion + clearance past the plain outer wall; the pocket is one wall thickness inside that. z of the pocket = the phone cavity.
        val bulges = ArrayList<Box>(); val pockets = ArrayList<Box>()
        var padLo = 0.0; var padHi = 0.0; var padFront = 0.0; var padBack = 0.0 // grid growth at x = 0, x = outL, y = 0, y = outW
        sketch?.bumpouts?.forEach { b ->
            val reach = b.protrusionMm + CaseDesign.BUMP_CLEARANCE; val c = CaseDesign.BUMP_CLEARANCE
            val xa = cx - b.x1 - c; val xb = cx - b.x0 + c; val ya = cy - b.y1 - c; val yb = cy - b.y0 + c
            val zc0 = wall; val zc1 = wall + thicknessMm + 2 * fit
            when (nearestSide((b.x0 + b.x1) / 2, (b.y0 + b.y1) / 2, lengthMm, widthMm)) {
                Side.LEFT -> { bulges += Box(outL - 1, outL + reach, ya - wall, yb + wall, 0.0, totalH); pockets += Box(outL - wall - 1, outL - wall + reach, ya, yb, zc0, zc1); padHi = max(padHi, reach) }
                Side.RIGHT -> { bulges += Box(-reach, 1.0, ya - wall, yb + wall, 0.0, totalH); pockets += Box(wall - reach, wall + 1, ya, yb, zc0, zc1); padLo = max(padLo, reach) }
                Side.TOP -> { bulges += Box(xa - wall, xb + wall, outW - 1, outW + reach, 0.0, totalH); pockets += Box(xa, xb, outW - wall - 1, outW - wall + reach, zc0, zc1); padBack = max(padBack, reach) }
                Side.BOTTOM -> { bulges += Box(xa - wall, xb + wall, -reach, 1.0, 0.0, totalH); pockets += Box(xa, xb, wall - reach, wall + 1, zc0, zc1); padFront = max(padFront, reach) }
            }
        }
        val fn = Sdf { x, y, z ->
            var d = slab(rrect(x, y, cx, cy, outL, outW, corner + fit + wall), z, 0.0, totalH)
            for (b in bulges) d = min(d, b.sdf(x, y, z))
            var cav = slab(rrect(x, y, cx, cy, cavL, cavW, corner + fit), z, wall, wall + thicknessMm + 2 * fit)
            for (b in pockets) cav = min(cav, b.sdf(x, y, z))
            d = max(d, -cav)
            d = max(d, -slab(rrect(x, y, cx, cy, cavL - 2 * lip, cavW - 2 * lip, max(0.01, corner + fit - lip)), z, wall - 0.01, totalH + 1))
            for (b in cuts) d = max(d, -b.sdf(x, y, z))
            d
        }
        val dense = surfaceNets(fn, -2 * stepMm - padLo, -2 * stepMm - padFront, -2 * stepMm, outL + 2 * stepMm + padHi, outW + 2 * stepMm + padBack, totalH + 2 * stepMm, stepMm, prune,
            if (!simplify || onProgress == null) onProgress else { p -> onProgress(p * SIMPLIFY_START) }, keepEdges)
        if (!simplify) return dense
        val slim = FlatSimplify.run(dense, budgetMs = simplifyBudgetMs, stats = stats, onProgress = onProgress?.let { cb -> { q -> cb(SIMPLIFY_START + (SIMPLIFY_DONE - SIMPLIFY_START) * q) } })
        onProgress?.invoke(1f)
        return slim
    }

    /**
     * Radius that rounds the sharp corners of an outline case's three offsets, for a mesh of step [stepMm]: [CaseDesign.OUTLINE_ROUND] at
     * the default step, 1.5 steps when the step is coarser.
     */
    internal fun outlineRound(stepMm: Double): Double = max(CaseDesign.OUTLINE_ROUND, 1.5 * stepMm)

    /** A box on a straight edge of an outline: origin ([ax], [ay]), t along the unit direction ([tx], [ty]), n along the outward normal (ty, -tx). A rotated box, so still an exact distance. */
    private class EdgeBox(val ax: Double, val ay: Double, val tx: Double, val ty: Double, t0: Double, t1: Double, n0: Double, n1: Double, z0: Double, z1: Double) {
        private val box = Box(t0, t1, n0, n1, z0, z1)
        fun sdf(x: Double, y: Double, z: Double): Double { val dx = x - ax; val dy = y - ay; return box.sdf(dx * tx + dy * ty, dx * ty - dy * tx, z) }
    }

    /**
     * A case around a polygon outline (ADR-0018 step F3), the same shell as [build] with the rounded rectangle replaced by the exact
     * signed distance to the polygon: outer shape = polygon grown by fit + wall, pocket = grown by fit, top opening = shrunk by lip - fit.
     * Growing rounds convex corners (radius fit in the pocket, fit + wall outside, ASSUMED) and would keep reflex corners sharp; shrinking
     * does the opposite. A sharp corner narrower than about a mesh step is where surface nets gave a surface that was not closed (two
     * sheets in one cell; seen on a plain triangle), so the corners an offset leaves sharp are rounded with [outlineRound] ([OffsetShape]):
     * the outer shape and the pocket are grown by that much more and shrunk back (their reflex corners get that radius; material is added
     * outside and the pocket only gets larger, so it still holds the polygon grown by the fit), and the top opening is shrunk by that much
     * more and grown back (its convex corners get that radius, so the lip covers slightly more of a pointed corner). Camera cut-outs go through the floor; other cut-outs and a bump-out sit on the nearest outline edge, cut square to
     * it ([OutlinePlan]). Refuses with [ExportRefused] for anything [CaseOutline.problems] lists. Everything about the outline is ESTIMATED;
     * no fit is claimed and nothing has been printed. The parameters after [bumpouts] are those of [build].
     */
    internal fun buildOutline(outline: CaseOutline, cutouts: List<CaseCutout> = emptyList(), bumpouts: List<CaseBumpout> = emptyList(), stepMm: Double = 0.3, onProgress: ((Float) -> Unit)? = null, prune: Boolean = true, simplify: Boolean = true, simplifyBudgetMs: Long = SIMPLIFY_BUDGET_MS, stats: FlatSimplify.Stats? = null, keepEdges: Boolean = true): Mesh {
        require(stepMm >= 0.1) { "step at least 0.1 mm" }
        val plan = OutlinePlan.of(outline, cutouts, bumpouts, stepMm)
        val fit = CaseDesign.FIT; val wall = CaseDesign.WALL; val lip = CaseDesign.LIP; val lipT = CaseDesign.LIP_T
        val h = plan.heightMm
        val totalH = wall + h + 2 * fit + lipT
        val m = CaseDesign.CUT_MARGIN; val c = CaseDesign.BUMP_CLEARANCE
        val holes = plan.holes.map { Box(it.x0 - m, it.x1 + m, it.y0 - m, it.y1 + m, -1.0, wall + 1) }
        // Same depths as the box path: a notch runs from 1 mm inside the object's face to 1 mm past the outer wall, open to the rim.
        val notches = plan.notches.map { EdgeBox(it.ax, it.ay, it.tx, it.ty, it.s0 - m, it.s1 + m, -1.0, fit + wall + 1, wall, wall + totalH) }
        val bulges = plan.bumps.map { EdgeBox(it.ax, it.ay, it.tx, it.ty, it.s0 - c - wall, it.s1 + c + wall, fit + wall - 1, fit + wall + it.protrusionMm + c, 0.0, totalH) }
        val pockets = plan.bumps.map { EdgeBox(it.ax, it.ay, it.tx, it.ty, it.s0 - c, it.s1 + c, fit - 1, fit + it.protrusionMm + c, wall, wall + h + 2 * fit) }
        val xs = plan.xs; val ys = plan.ys
        // Each offset is taken past its target by r and then back, which rounds the corners the plain offset leaves sharp (see the KDoc).
        val r = outlineRound(stepMm)
        val outer = OffsetShape(xs, ys, fit + wall + r); val pocket = OffsetShape(xs, ys, fit + r); val opening = OffsetShape(xs, ys, -(lip - fit) - r)
        // The three outline fields depend on x and y only, and a grid column is asked for at every z, so they are kept per column. Only points
        // that are exactly grid points are kept (the same doubles the mesher passes); anything else is computed. Values are the same either way.
        val gx0 = plan.minX - 2 * stepMm; val gy0 = plan.minY - 2 * stepMm
        val cnx = ((plan.maxX + 2 * stepMm - gx0) / stepMm).toInt() + 2; val cny = ((plan.maxY + 2 * stepMm - gy0) / stepMm).toInt() + 2
        val cOuter = DoubleArray(cnx * cny); cOuter.fill(Double.NaN); val cPocket = DoubleArray(cnx * cny); val cOpening = DoubleArray(cnx * cny)
        val fn = Sdf { x, y, z ->
            val i = ((x - gx0) / stepMm + 0.5).toInt(); val j = ((y - gy0) / stepMm + 0.5).toInt()
            val at = if (i in 0 until cnx && j in 0 until cny && gx0 + i * stepMm == x && gy0 + j * stepMm == y) j * cnx + i else -1
            val fOuter: Double; val fPocket: Double; val fOpening: Double
            if (at >= 0 && !cOuter[at].isNaN()) { fOuter = cOuter[at]; fPocket = cPocket[at]; fOpening = cOpening[at] }
            else {
                val p = OutlinePlan.signedDistance(xs, ys, x, y)
                fOuter = outer.sd(x, y, p) + r; fPocket = pocket.sd(x, y, p) + r; fOpening = opening.sd(x, y, p) - r
                if (at >= 0) { cOuter[at] = fOuter; cPocket[at] = fPocket; cOpening[at] = fOpening }
            }
            var d = slab(fOuter, z, 0.0, totalH)
            for (b in bulges) d = min(d, b.sdf(x, y, z))
            var cav = slab(fPocket, z, wall, wall + h + 2 * fit)
            for (b in pockets) cav = min(cav, b.sdf(x, y, z))
            d = max(d, -cav)
            d = max(d, -slab(fOpening, z, wall - 0.01, totalH + 1))
            for (b in holes) d = max(d, -b.sdf(x, y, z))
            for (b in notches) d = max(d, -b.sdf(x, y, z))
            d
        }
        val dense = surfaceNets(fn, plan.minX - 2 * stepMm, plan.minY - 2 * stepMm, -2 * stepMm, plan.maxX + 2 * stepMm, plan.maxY + 2 * stepMm, totalH + 2 * stepMm, stepMm, prune,
            if (!simplify || onProgress == null) onProgress else { q -> onProgress(q * SIMPLIFY_START) }, keepEdges).let { weldCoincident(it) }
        if (!simplify) return dense
        val slim = FlatSimplify.run(dense, budgetMs = simplifyBudgetMs, stats = stats, onProgress = onProgress?.let { cb -> { q -> cb(SIMPLIFY_START + (SIMPLIFY_DONE - SIMPLIFY_START) * q) } })
        onProgress?.invoke(1f)
        return slim
    }

    /**
     * Joins vertices that sit on the same spot and drops the triangles that collapse. Surface nets give each cell one vertex; when a sharp
     * corner of the field lies exactly on a grid point, two neighbouring cells get the same position and the triangles between them have no
     * area. A polygon outline has sharp corners (the box path has none and does not call this, so its bytes do not change). Only vertices
     * closer than 1e-8 mm in a triangle of zero area are joined; nothing else moves. Returns [m] itself when there is nothing to join.
     */
    internal fun weldCoincident(m: Mesh): Mesh {
        val v = m.vertices; val t = m.triangles
        val parent = IntArray(m.vertexCount) { it }
        fun find(i: Int): Int { var r = i; while (parent[r] != r) r = parent[r]; var c = i; while (parent[c] != r) { val nx = parent[c]; parent[c] = r; c = nx }; return r }
        fun len2(a: Int, b: Int): Double { val dx = v[3 * a] - v[3 * b]; val dy = v[3 * a + 1] - v[3 * b + 1]; val dz = v[3 * a + 2] - v[3 * b + 2]; return dx * dx + dy * dy + dz * dz }
        var joined = 0
        for (k in t.indices step 3) {
            val a = t[k]; val b = t[k + 1]; val c = t[k + 2]
            val ux = v[3 * b] - v[3 * a]; val uy = v[3 * b + 1] - v[3 * a + 1]; val uz = v[3 * b + 2] - v[3 * a + 2]
            val wx = v[3 * c] - v[3 * a]; val wy = v[3 * c + 1] - v[3 * a + 1]; val wz = v[3 * c + 2] - v[3 * a + 2]
            val cx = uy * wz - uz * wy; val cy = uz * wx - ux * wz; val cz = ux * wy - uy * wx
            if (cx * cx + cy * cy + cz * cz > 1e-24) continue
            val ab = len2(a, b); val bc = len2(b, c); val ca = len2(c, a)
            val (p, q, d) = if (ab <= bc && ab <= ca) Triple(a, b, ab) else if (bc <= ca) Triple(b, c, bc) else Triple(c, a, ca)
            if (d > 1e-16) continue // three corners on one line, no two on one spot: left alone
            val rp = find(p); val rq = find(q)
            if (rp != rq) { parent[maxOf(rp, rq)] = minOf(rp, rq); joined++ }
        }
        if (joined == 0) return m
        val index = IntArray(m.vertexCount) { -1 }
        var verts = DoubleArray(v.size); var nv = 0
        val tris = IntArray(t.size); var nt = 0
        for (k in t.indices step 3) {
            val a = find(t[k]); val b = find(t[k + 1]); val c = find(t[k + 2])
            if (a == b || b == c || a == c) continue
            for (r in intArrayOf(a, b, c)) {
                if (index[r] < 0) { verts[3 * nv] = v[3 * r]; verts[3 * nv + 1] = v[3 * r + 1]; verts[3 * nv + 2] = v[3 * r + 2]; index[r] = nv++ }
                tris[nt++] = index[r]
            }
        }
        verts = verts.copyOf(3 * nv)
        return Mesh(verts, tris.copyOf(nt))
    }

    /**
     * Surface nets with sharp edges kept ([Extract.sharpen]) on [f] (negative inside) over the box from (x0,y0,z0) to (x1,y1,z1); the surface must not touch the box faces.
     * [f] must be 1-Lipschitz (a signed distance or a max/min of them; the rounded rectangle, boxes and slabs used here are).
     * With [prune] the grid is searched top-down in blocks: the field is read at a block's centre, and a block whose centre value
     * exceeds its half-diagonal cannot hold the surface, so none of its points is evaluated (they only get the sign). Blocks that may hold
     * it are split down to 2x2x2 cells, whose points are evaluated exactly (a point shared with a skipped block is evaluated once, exact
     * values win over signs). Every cell that holds a crossing lies in such a leaf, so the mesh is the one the unpruned grid gives.
     * [onProgress] gets 0..1 after each top-level block; it may throw to abort.
     */
    internal fun surfaceNets(f: Sdf, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, h: Double, prune: Boolean = true, onProgress: ((Float) -> Unit)? = null, keepEdges: Boolean = true): Mesh {
        val nx = ((x1 - x0) / h).toInt() + 2; val ny = ((y1 - y0) / h).toInt() + 2; val nz = ((z1 - z0) / h).toInt() + 2
        val sx1 = nx; val sxy = nx * ny
        // NaN = not read yet (counts as outside); +-SIGN = sign only, from a skipped block; anything else = exact value.
        val v = FloatArray(nx * ny * nz); v.fill(Float.NaN)
        val sign = 1e9f
        // leaf blocks (cell ranges) that may hold the surface, packed as i, j, k, di, dj, dk
        var leaves = IntArray(6 * 4096); var nl = 0
        val half = h * 0.5
        fun exact(i0: Int, j0: Int, k0: Int, i1: Int, j1: Int, k1: Int) {
            for (k in k0..k1) for (j in j0..j1) { val row = k * sxy + j * sx1; for (i in i0..i1) { val a = v[row + i]; if (a.isNaN() || a >= sign || a <= -sign) v[row + i] = f.at(x0 + i * h, y0 + j * h, z0 + k * h).toFloat() } }
        }
        fun visit(i0: Int, j0: Int, k0: Int, size: Int) {
            val i1 = minOf(i0 + size, nx - 1); val j1 = minOf(j0 + size, ny - 1); val k1 = minOf(k0 + size, nz - 1)
            val di = i1 - i0; val dj = j1 - j0; val dk = k1 - k0
            if (prune) {
                val c = f.at(x0 + (i0 + i1) * half, y0 + (j0 + j1) * half, z0 + (k0 + k1) * half)
                val r = half * sqrt((di * di + dj * dj + dk * dk).toDouble()) + 1e-6
                if (abs(c) > r) {
                    if (c < 0) for (k in k0..k1) for (j in j0..j1) { val row = k * sxy + j * sx1; for (i in i0..i1) if (v[row + i].isNaN()) v[row + i] = -sign }
                    return
                }
            }
            if (size > 2 && prune) {
                val s2 = size / 2
                for (dz in 0..1) for (dy in 0..1) for (dx in 0..1) {
                    val a = i0 + dx * s2; val b = j0 + dy * s2; val c = k0 + dz * s2
                    if (a < nx - 1 && b < ny - 1 && c < nz - 1) visit(a, b, c, s2)
                }
                return
            }
            exact(i0, j0, k0, i1, j1, k1)
            if (6 * (nl + 1) > leaves.size) leaves = leaves.copyOf(leaves.size * 2)
            val o = 6 * nl++
            leaves[o] = i0; leaves[o + 1] = j0; leaves[o + 2] = k0; leaves[o + 3] = di; leaves[o + 4] = dj; leaves[o + 5] = dk
        }
        val top = if (prune) 16 else maxOf(nx, ny, nz)
        val tnx = (nx - 1 + top - 1) / top; val tny = (ny - 1 + top - 1) / top; val tnz = (nz - 1 + top - 1) / top
        var done = 0
        for (bk in 0 until tnz) for (bj in 0 until tny) for (bi in 0 until tnx) {
            visit(bi * top, bj * top, bk * top, top)
            done++
            onProgress?.invoke(done.toFloat() / (tnx * tny * tnz))
        }
        val ex = Extract(f, v, nx, ny, nz, x0, y0, z0, h, keepEdges)
        for (l in 0 until nl) ex.cells(leaves, 6 * l)
        for (l in 0 until nl) ex.quads(leaves, 6 * l)
        return Mesh(ex.verts.copyOf(3 * ex.count), ex.tris.copyOf(ex.tn))
    }

    /**
     * Vertex placement and quad emission over the leaf blocks. A class with one small method per leaf (rather than loops inside one big
     * function) so that a runtime that compiles by call count (Android's ART with a debug install) reaches compiled code early.
     */
    private class Extract(val f: Sdf, val v: FloatArray, val nx: Int, val ny: Int, val nz: Int, val x0: Double, val y0: Double, val z0: Double, val h: Double, val keepEdges: Boolean) {
        val sx1 = nx; val sxy = nx * ny
        val cx1 = nx - 1; val cxy = (nx - 1) * (ny - 1)
        val cell = IntArray((nx - 1) * (ny - 1) * (nz - 1)) { -1 }
        var verts = DoubleArray(3 * 1024); var count = 0
        var tris = IntArray(3 * 4096); var tn = 0
        // corner offsets in the value grid, in the order of the original corner table
        val co = intArrayOf(0, 1, sx1, sx1 + 1, sxy, sxy + 1, sxy + sx1, sxy + sx1 + 1)
        val cqx = intArrayOf(0, 1, 0, 1, 0, 1, 0, 1); val cqy = intArrayOf(0, 0, 1, 1, 0, 0, 1, 1); val cqz = intArrayOf(0, 0, 0, 0, 1, 1, 1, 1)
        val ea = intArrayOf(0, 2, 4, 6, 0, 1, 4, 5, 0, 1, 2, 3); val eb = intArrayOf(1, 3, 5, 7, 2, 3, 6, 7, 4, 5, 6, 7)

        fun cells(leaves: IntArray, o: Int) {
            val bi = leaves[o]; val bj = leaves[o + 1]; val bk = leaves[o + 2]
            for (k in bk until bk + leaves[o + 5]) for (j in bj until bj + leaves[o + 4]) for (i in bi until bi + leaves[o + 3]) cell(i, j, k)
        }

        /** The vertex of the current cell, in cell units (0..1): the mean of the crossings, moved by [sharpen]. */
        private var px = 0.0; private var py = 0.0; private var pz = 0.0
        /** Crossing points (cell units) and unit normals of the current cell. */
        private val cp = DoubleArray(36); private val cn = DoubleArray(36)

        /** Whether the field is not linear over the cell, seen from its corner values: true for every cell an edge goes through more than marginally. */
        private fun bent(base: Int): Boolean {
            val v0 = v[base]; val gx = v[base + 1] - v0; val gy = v[base + sx1] - v0; val gz = v[base + sxy] - v0
            val lim = (0.05 * h).toFloat()
            return abs(v[base + co[3]] - v0 - gx - gy) > lim || abs(v[base + co[5]] - v0 - gx - gz) > lim ||
                abs(v[base + co[6]] - v0 - gy - gz) > lim || abs(v[base + co[7]] - v0 - gx - gy - gz) > lim
        }

        private fun at(i: Int, j: Int, k: Int, x: Double, y: Double, z: Double): Double = f.at(x0 + (i + x) * h, y0 + (j + y) * h, z0 + (k + z) * h)

        /**
         * Dual contouring step for a cell with a sharp edge or corner: the vertex goes where the tangent planes at the crossings meet
         * (least squares; along an edge, where the planes leave it free, it stays at the mean). Cells whose normals are all within
         * about 37 degrees keep the mean, and so does a cell whose solution lies outside it: the vertex never leaves its cell, so the
         * connections, and with them whether the surface is closed, are those of plain surface nets.
         */
        private fun sharpen(i: Int, j: Int, k: Int, base: Int, mask: Int) {
            var n = 0
            for (e in 0 until 12) {
                val a = ea[e]; val b = eb[e]
                if (((mask shr a) and 1) == ((mask shr b) and 1)) continue
                val ax = cqx[a].toDouble(); val ay = cqy[a].toDouble(); val az = cqz[a].toDouble()
                val dx = cqx[b] - ax; val dy = cqy[b] - ay; val dz = cqz[b] - az
                // the zero on the cell edge; interpolation is exact unless a bend of the field lies on it, then bisect
                val da = v[base + co[a]].toDouble(); val db = v[base + co[b]].toDouble()
                var t = da / (da - db)
                if (abs(at(i, j, k, ax + t * dx, ay + t * dy, az + t * dz)) > 1e-5) {
                    var lo = 0.0; var hi = 1.0; val neg = da < 0
                    repeat(16) { t = (lo + hi) / 2; if ((at(i, j, k, ax + t * dx, ay + t * dy, az + t * dz) < 0) == neg) lo = t else hi = t }
                }
                val x = ax + t * dx; val y = ay + t * dy; val z = az + t * dz
                val d = 1e-4
                val gx = at(i, j, k, x + d, y, z) - at(i, j, k, x - d, y, z); val gy = at(i, j, k, x, y + d, z) - at(i, j, k, x, y - d, z); val gz = at(i, j, k, x, y, z + d) - at(i, j, k, x, y, z - d)
                val len = sqrt(gx * gx + gy * gy + gz * gz)
                if (len < d * h) continue // on a ridge of the field, no normal
                cp[3 * n] = x; cp[3 * n + 1] = y; cp[3 * n + 2] = z
                cn[3 * n] = gx / len; cn[3 * n + 1] = gy / len; cn[3 * n + 2] = gz / len
                n++
            }
            var least = 1.0
            for (p in 0 until n) for (q in 0 until p) least = min(least, cn[3 * p] * cn[3 * q] + cn[3 * p + 1] * cn[3 * q + 1] + cn[3 * p + 2] * cn[3 * q + 2])
            if (least > 0.8) return
            // (N'N + w I) s = N'r for the step s from the mean; the small weight w only holds the directions no plane decides
            val w = 1e-3
            var xx = w; var yy = w; var zz = w; var xy = 0.0; var xz = 0.0; var yz = 0.0; var rx = 0.0; var ry = 0.0; var rz = 0.0
            for (p in 0 until n) {
                val nx = cn[3 * p]; val ny = cn[3 * p + 1]; val nz = cn[3 * p + 2]
                val r = nx * (cp[3 * p] - px) + ny * (cp[3 * p + 1] - py) + nz * (cp[3 * p + 2] - pz)
                xx += nx * nx; yy += ny * ny; zz += nz * nz; xy += nx * ny; xz += nx * nz; yz += ny * nz
                rx += nx * r; ry += ny * r; rz += nz * r
            }
            val c0 = yy * zz - yz * yz; val c1 = xz * yz - xy * zz; val c2 = xy * yz - xz * yy
            val det = xx * c0 + xy * c1 + xz * c2
            val x = px + (c0 * rx + c1 * ry + c2 * rz) / det
            val y = py + (c1 * rx + (xx * zz - xz * xz) * ry + (xy * xz - xx * yz) * rz) / det
            val z = pz + (c2 * rx + (xy * xz - xx * yz) * ry + (xx * yy - xy * xy) * rz) / det
            if (x in 0.0..1.0 && y in 0.0..1.0 && z in 0.0..1.0) { px = x; py = y; pz = z }
        }

        private fun cell(i: Int, j: Int, k: Int) {
            val base = k * sxy + j * sx1 + i
            var mask = 0
            for (c in 0 until 8) if (v[base + co[c]] < 0f) mask = mask or (1 shl c)
            if (mask == 0 || mask == 255) return
            var sx = 0.0; var sy = 0.0; var sz = 0.0; var n = 0
            for (e in 0 until 12) {
                val a = ea[e]; val b = eb[e]
                if (((mask shr a) and 1) == ((mask shr b) and 1)) continue
                val da = v[base + co[a]].toDouble(); val db = v[base + co[b]].toDouble()
                val t = da / (da - db)
                sx += cqx[a] + t * (cqx[b] - cqx[a]); sy += cqy[a] + t * (cqy[b] - cqy[a]); sz += cqz[a] + t * (cqz[b] - cqz[a]); n++
            }
            if (3 * (count + 1) > verts.size) verts = verts.copyOf(verts.size * 2)
            px = sx / n; py = sy / n; pz = sz / n
            if (keepEdges && bent(base)) sharpen(i, j, k, base, mask)
            verts[3 * count] = x0 + (i + px) * h; verts[3 * count + 1] = y0 + (j + py) * h; verts[3 * count + 2] = z0 + (k + pz) * h
            cell[k * cxy + j * cx1 + i] = count++
        }

        fun quads(leaves: IntArray, o: Int) {
            val bi = leaves[o]; val bj = leaves[o + 1]; val bk = leaves[o + 2]
            for (k in maxOf(1, bk) until minOf(bk + leaves[o + 5], nz - 1)) for (j in maxOf(1, bj) until minOf(bj + leaves[o + 4], ny - 1)) for (i in maxOf(1, bi) until minOf(bi + leaves[o + 3], nx - 1)) {
                val base = k * sxy + j * sx1 + i
                val p = v[base] < 0f
                val cb = k * cxy + j * cx1 + i
                if (p != (v[base + 1] < 0f)) quad(cell[cb - cx1 - cxy], cell[cb - cxy], cell[cb], cell[cb - cx1], p)
                if (p != (v[base + sx1] < 0f)) quad(cell[cb - 1 - cxy], cell[cb - 1], cell[cb], cell[cb - cxy], p)
                if (p != (v[base + sxy] < 0f)) quad(cell[cb - 1 - cx1], cell[cb - cx1], cell[cb], cell[cb - 1], p)
            }
        }

        /** Dot product of the (unscaled) normals of triangles pqr and stu; negative when one is turned over against the other. */
        private fun facing(p: Int, q: Int, r: Int, s: Int, t: Int, u: Int): Double {
            fun n(a: Int, b: Int, c: Int, k: Int): Double {
                val i = (k + 1) % 3; val j = (k + 2) % 3
                return (verts[3 * b + i] - verts[3 * a + i]) * (verts[3 * c + j] - verts[3 * a + j]) - (verts[3 * b + j] - verts[3 * a + j]) * (verts[3 * c + i] - verts[3 * a + i])
            }
            return n(p, q, r, 0) * n(s, t, u, 0) + n(p, q, r, 1) * n(s, t, u, 1) + n(p, q, r, 2) * n(s, t, u, 2)
        }

        private fun quad(a: Int, b: Int, c: Int, d: Int, forward: Boolean) {
            if (a < 0 || b < 0 || c < 0 || d < 0) return
            if (tn + 6 > tris.size) tris = tris.copyOf(tris.size * 2)
            // A vertex moved onto an edge can make the quad concave; the diagonal a-c would then turn one triangle over, and b-d does not.
            if (keepEdges && facing(a, b, c, a, c, d) < 0 && facing(a, b, d, b, c, d) > 0) {
                tris[tn++] = a; tris[tn++] = if (forward) b else d; tris[tn++] = if (forward) d else b
                tris[tn++] = b; tris[tn++] = if (forward) c else d; tris[tn++] = if (forward) d else c
                return
            }
            if (forward) { tris[tn++] = a; tris[tn++] = b; tris[tn++] = c; tris[tn++] = a; tris[tn++] = c; tris[tn++] = d }
            else { tris[tn++] = a; tris[tn++] = d; tris[tn++] = c; tris[tn++] = a; tris[tn++] = c; tris[tn++] = b }
        }
    }
}
