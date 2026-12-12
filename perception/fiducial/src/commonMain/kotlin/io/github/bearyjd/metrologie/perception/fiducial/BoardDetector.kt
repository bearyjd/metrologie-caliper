package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.perception.CameraModel
import io.github.bearyjd.metrologie.perception.Pose3
import io.github.bearyjd.metrologie.perception.PoseEstimate
import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.TimeNs
import io.github.bearyjd.metrologie.perception.markeronly.BoardObservation
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Printed board: a [cols] x [rows] grid of [MarkerDictionary] markers, ids row-major from 0 (so up to
 * [MarkerDictionary.SIZE] markers). Board frame: origin at the top-left corner of marker 0, x right, y down along the
 * sheet, z into the sheet (right-handed). Sizes are NOMINAL design values (PLACEHOLDER until E8-1 verifies the printed
 * scale against the caliper, DATA_MODEL BoardScale); a metric pose is only as good as the print.
 */
public data class BoardLayout(val cols: Int, val rows: Int, val markerMm: Double, val pitchMm: Double, val ring: Boolean = false) {
    init { require(cols > 0 && rows > 0 && cols * rows <= MarkerDictionary.SIZE && markerMm > 0 && pitchMm >= markerMm) }

    /** Ids that are actually printed: all of them, or only the border cells when [ring] (the inside is a blank stage for a part). */
    public fun printedIds(): List<Int> = (0 until cols * rows).filter { !ring || it % cols == 0 || it % cols == cols - 1 || it / cols == 0 || it / cols == rows - 1 }

    /** Blank stage inside a ring board as (x0, y0, x1, y1) mm in the board frame, or null for a full grid. */
    public fun stageMm(): DoubleArray? =
        if (!ring) null else doubleArrayOf(markerMm, markerMm, (cols - 1) * pitchMm, (rows - 1) * pitchMm)

    /** Corner k (0 TL, 1 TR, 2 BR, 3 BL, clockwise as seen on the sheet) of marker [id] as (x, y) in mm, or null for an unknown id. */
    public fun corner(id: Int, k: Int): DoubleArray? {
        if (id !in 0 until cols * rows) return null
        val x0 = (id % cols) * pitchMm; val y0 = (id / cols) * pitchMm
        return doubleArrayOf(if (k == 1 || k == 2) x0 + markerMm else x0, if (k >= 2) y0 + markerMm else y0)
    }

    public companion object {
        /** 4 x 3 markers, 30 mm markers on a 40 mm pitch: PLACEHOLDER design, not a verified printed board. */
        public val PLACEHOLDER: BoardLayout = BoardLayout(4, 3, 30.0, 40.0)

        /**
         * Part stage: 12 markers (30 mm) in a ring, 52 mm pitch, around a blank 126 x 126 mm area (outer 186 x 186 mm; fits A4 and Letter
         * with the scale bar). PLACEHOLDER nominal design like the grid board; the same ids sit at different places than on [PLACEHOLDER],
         * so a detector must be told which board it looks at.
         */
        public val STAGE: BoardLayout = BoardLayout(4, 4, 30.0, 52.0, ring = true)
    }
}

/** One decoded marker: canonical corner order (TL, TR, BR, BL of the printed marker) in image pixels. */
public data class DetectedMarker(val id: Int, val cornersPx: List<DoubleArray>, val hammingErrors: Int)

/**
 * Pose and quality of one board sighting. The pose is the board frame expressed in the camera frame (x right, y down,
 * z forward; metres), i.e. the camera-from-board transform PnP returns, in the analysis image's own orientation.
 * ESTIMATED from an ASSUMED pinhole camera ([CameraModel.calibrated] = false) and pixel-level corners: it is a
 * registration input for overlays, never a measurement and never an accuracy statement. [residualPx] is the corner
 * reprojection RMS under that assumed camera: a consistency indicator, not an error bound.
 */
public data class BoardDetection(
    val markers: List<DetectedMarker>,
    val camera: CameraModel,
    val pose: PoseEstimate,
    val residualPx: Double,
)

public class BoardDetector(
    private val layout: BoardLayout = BoardLayout.PLACEHOLDER,
    /** ASSUMED focal length as a multiple of image width (0.8 is roughly a 64 degree horizontal field of view). Replace with calibrated intrinsics (E8-3). */
    private val assumedFocalOverWidth: Double = 0.8,
    private val cameraId: String = "assumed-pinhole",
) {
    /** Candidate quads that passed the geometric prefilter in the last [detectMarkers] call (diagnostics only). */
    public var lastCandidateCount: Int = 0
        private set

    /** True when the last [detectMarkers] saw markers of a different board layout (HYPOTHESIS heuristic: two or more unprinted ids); [detect] then refuses. */
    public var lastOtherBoard: Boolean = false
        private set

    /** Full pipeline. Null unless at least two layout markers are decoded (one marker would fit a homography with zero residual by construction). */
    public fun detect(image: GrayImage): BoardDetection? {
        val markers = detectMarkers(image)
        if (lastOtherBoard) return null
        return estimatePose(image.width, image.height, markers)
    }

    public fun observe(image: GrayImage, timestamp: TimeNs): BoardObservation? {
        val d = detect(image) ?: return null
        return BoardObservation(timestamp, d.camera, d.pose, d.markers.size, d.residualPx)
    }

    public fun detectMarkers(image: GrayImage): List<DetectedMarker> {
        val integral = integralImage(image)
        val w = image.width; val h = image.height
        // Multi-scale: the adaptive-threshold window must be larger than a marker's border strip, so one window size only
        // suits one marker size. Every scale yields candidates, each decoded by the same strict decoder (border, contrast,
        // dictionary distance). More scales also mean more candidates and more chances of a chance dictionary hit (growing
        // roughly linearly with the scale count), so this does NOT make false detections impossible: a false hit that
        // reuses the id of a real marker makes the duplicate filter below drop the real one as well. The false-positive
        // tests (noise, stripes, text, random texture) are synthetic evidence only. When one marker decodes at several
        // scales the better decode is kept (fewer corrected bits, then larger quad), see [better].
        var candidates = 0
        val found = ArrayList<DetectedMarker>()
        var r = max(MIN_RADIUS, max(w, h) / 40)
        val rMax = max(w, h) / 4
        while (true) {
            val quads = findQuads(image, darkMask(image, integral, r))
            candidates += quads.size
            for (q in quads) decode(image, q)?.let { mergeInto(found, it) }
            if (r >= rMax) break
            r = minOf(r * 2, rMax)
        }
        lastCandidateCount = candidates
        // A repeated id is ambiguous (reflection, or a false positive): drop all copies rather than guess.
        val dup = found.groupBy { it.id }.filterValues { it.size > 1 }.keys
        val unique = found.filter { it.id !in dup }
        val printed = layout.printedIds().toSet()
        // Two or more ids this layout never prints (but the dictionary has) mean a different board is in view (for example the
        // stage ring seen by the grid detector): fitting those markers to this layout would give a confidently wrong pose.
        lastOtherBoard = unique.count { it.id !in printed } >= 2
        return unique.filter { it.id in printed }
    }

    /**
     * Preference between two decodes of the same physical marker: fewer corrected bits, then the larger quad. A window
     * too small for a large marker thresholds only the border edges, so its quad can sit inward of the true outline;
     * the larger quad of an equally good decode is the one that reaches the outline.
     */
    internal fun mergeInto(found: MutableList<DetectedMarker>, m: DetectedMarker) {
        val i = found.indexOfFirst { sameMarker(it, m) }
        if (i < 0) found.add(m) else if (better(m, found[i])) found[i] = m
    }

    private fun better(a: DetectedMarker, b: DetectedMarker): Boolean {
        if (a.hammingErrors != b.hammingErrors) return a.hammingErrors < b.hammingErrors
        return quadArea(a) > quadArea(b)
    }

    private fun quadArea(m: DetectedMarker): Double {
        var s = 0.0
        for (i in 0 until 4) { val p = m.cornersPx[i]; val q = m.cornersPx[(i + 1) % 4]; s += p[0] * q[1] - q[0] * p[1] }
        return kotlin.math.abs(s) / 2
    }

    /** The same physical marker seen at two scales: same id and centres closer than a quarter of its side. */
    private fun sameMarker(a: DetectedMarker, b: DetectedMarker): Boolean {
        if (a.id != b.id) return false
        fun cx(m: DetectedMarker) = m.cornersPx.sumOf { it[0] } / 4
        fun cy(m: DetectedMarker) = m.cornersPx.sumOf { it[1] } / 4
        val sx = a.cornersPx[1][0] - a.cornersPx[0][0]; val sy = a.cornersPx[1][1] - a.cornersPx[0][1]
        val dx = cx(a) - cx(b); val dy = cy(a) - cy(b)
        return sqrt(dx * dx + dy * dy) < sqrt(sx * sx + sy * sy) / 4
    }

    // ---- quad candidates -------------------------------------------------------------------------------------------

    private fun findQuads(img: GrayImage, dark: BooleanArray): List<Array<DoubleArray>> {
        val w = img.width; val h = img.height
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val members = IntArray(w * h)
        val out = ArrayList<Array<DoubleArray>>()
        for (start in 0 until w * h) {
            if (!dark[start] || seen[start]) continue
            var sp = 0
            stack[sp++] = start; seen[start] = true
            var area = 0
            var touchesBorder = false
            while (sp > 0) {
                val p = stack[--sp]
                val x = p % w; val y = p / w
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) touchesBorder = true
                members[area++] = p
                if (x > 0 && dark[p - 1] && !seen[p - 1]) { seen[p - 1] = true; stack[sp++] = p - 1 }
                if (x < w - 1 && dark[p + 1] && !seen[p + 1]) { seen[p + 1] = true; stack[sp++] = p + 1 }
                if (y > 0 && dark[p - w] && !seen[p - w]) { seen[p - w] = true; stack[sp++] = p - w }
                if (y < h - 1 && dark[p + w] && !seen[p + w]) { seen[p + w] = true; stack[sp++] = p + w }
            }
            // A blob cut by the frame edge has no true outline: its "corners" are clip points, so it must never decode.
            if (area < MIN_AREA || touchesBorder) continue
            val c = corners(members, area, w)
            if (!plausibleQuad(c, area)) continue
            out.add(c)
        }
        return out
    }

    /**
     * Corners of a (near-)convex blob at any rotation: A = pixel farthest from the centroid, B = farthest from A (the
     * opposite corner of a square), C and D = farthest from line AB on either side. Returned clockwise on screen (y down).
     * Pixel-level only (no sub-pixel refinement; FUTURE).
     */
    private fun corners(members: IntArray, n: Int, w: Int): Array<DoubleArray> {
        var mx = 0.0; var my = 0.0
        for (i in 0 until n) { mx += members[i] % w; my += members[i] / w }
        mx /= n; my /= n
        fun far(px: Double, py: Double): Int {
            var best = members[0]; var bd = -1.0
            for (i in 0 until n) {
                val x = (members[i] % w) - px; val y = (members[i] / w) - py
                val d = x * x + y * y
                if (d > bd) { bd = d; best = members[i] }
            }
            return best
        }
        val a = far(mx, my)
        val ax = (a % w).toDouble(); val ay = (a / w).toDouble()
        val b = far(ax, ay)
        val bx = (b % w).toDouble(); val by = (b / w).toDouble()
        val dx = bx - ax; val dy = by - ay
        var c = a; var cd = 0.0; var d = a; var dd = 0.0
        for (i in 0 until n) {
            val s = dx * ((members[i] / w) - ay) - dy * ((members[i] % w) - ax) // signed, proportional to distance from AB
            if (s > cd) { cd = s; c = members[i] }
            if (s < dd) { dd = s; d = members[i] }
        }
        fun pt(i: Int) = doubleArrayOf((i % w).toDouble(), (i / w).toDouble())
        val q = arrayOf(pt(a), pt(c), pt(b), pt(d))
        var sh = 0.0
        for (i in 0 until 4) { val p = q[i]; val r = q[(i + 1) % 4]; sh += p[0] * r[1] - r[0] * p[1] }
        return if (sh >= 0) q else arrayOf(q[0], q[3], q[2], q[1])
    }

    private fun plausibleQuad(c: Array<DoubleArray>, componentArea: Int): Boolean {
        var shoelace = 0.0
        var sign = 0
        for (i in 0 until 4) {
            val a = c[i]; val b = c[(i + 1) % 4]; val d = c[(i + 2) % 4]
            val len = sqrt((b[0] - a[0]) * (b[0] - a[0]) + (b[1] - a[1]) * (b[1] - a[1]))
            if (len < MIN_SIDE_PX) return false
            shoelace += a[0] * b[1] - b[0] * a[1]
            val cross = (b[0] - a[0]) * (d[1] - b[1]) - (b[1] - a[1]) * (d[0] - b[0])
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        if (shoelace <= 0) return false // clockwise on screen (y down) only: rejects mirrored/degenerate hulls
        val quadArea = shoelace / 2
        val fill = componentArea / quadArea
        return fill in 0.3..1.05
    }

    private fun integralImage(img: GrayImage): LongArray {
        val w = img.width; val h = img.height
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) {
                row += img[x, y]
                integral[(y + 1) * (w + 1) + x + 1] = integral[y * (w + 1) + x + 1] + row
            }
        }
        return integral
    }

    /** Local-mean adaptive threshold (window half-size [r] px) over the [integral] image. */
    private fun darkMask(img: GrayImage, integral: LongArray, r: Int): BooleanArray {
        val w = img.width; val h = img.height
        val mask = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - r); val y1 = minOf(h, y + r + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - r); val x1 = minOf(w, x + r + 1)
                val sum = integral[y1 * (w + 1) + x1] - integral[y0 * (w + 1) + x1] - integral[y1 * (w + 1) + x0] + integral[y0 * (w + 1) + x0]
                val mean = sum.toDouble() / ((x1 - x0) * (y1 - y0))
                mask[y * w + x] = img[x, y] < mean - THRESH_OFFSET
            }
        }
        return mask
    }

    // ---- decoding --------------------------------------------------------------------------------------------------

    private fun decode(img: GrayImage, q: Array<DoubleArray>): DetectedMarker? {
        val g = 7
        val h = Homography.fit(
            doubleArrayOf(0.0, g.toDouble(), g.toDouble(), 0.0), doubleArrayOf(0.0, 0.0, g.toDouble(), g.toDouble()),
            DoubleArray(4) { q[it][0] + 0.5 }, DoubleArray(4) { q[it][1] + 0.5 },
        ) ?: return null
        val v = Array(g) { DoubleArray(g) }
        var lo = 255.0; var hi = 0.0
        for (i in 0 until g) for (j in 0 until g) {
            val p = Homography.apply(h, j + 0.5, i + 0.5)
            if (p[0] < 0 || p[1] < 0 || p[0] >= img.width || p[1] >= img.height) return null
            val s = img.sample(p[0], p[1])
            v[i][j] = s
            if (s < lo) lo = s
            if (s > hi) hi = s
        }
        if (hi - lo < MIN_CONTRAST) return null
        val thr = (hi + lo) / 2
        for (i in 0 until g) for (j in 0 until g) if ((i == 0 || j == 0 || i == g - 1 || j == g - 1) && v[i][j] >= thr) return null
        var code = 0
        for (i in 0 until MarkerDictionary.N) for (j in 0 until MarkerDictionary.N) if (v[i + 1][j + 1] >= thr) code = code or (1 shl (i * MarkerDictionary.N + j))
        val (id, rot) = MarkerDictionary.match(code) ?: return null
        val errs = (MarkerDictionary.rotations(MarkerDictionary.codes[id])[rot] xor code).countOneBits()
        // Canonical corner k sits at observed corner (k + rot) % 4.
        return DetectedMarker(id, List(4) { k -> q[(k + rot) % 4] }, errs)
    }

    // ---- pose ------------------------------------------------------------------------------------------------------

    internal fun estimatePose(w: Int, hgt: Int, markers: List<DetectedMarker>): BoardDetection? {
        if (markers.size < 2) return null
        val sx = ArrayList<Double>(); val sy = ArrayList<Double>(); val dx = ArrayList<Double>(); val dy = ArrayList<Double>()
        for (m in markers) for (k in 0 until 4) {
            val c = layout.corner(m.id, k) ?: return null
            sx.add(c[0]); sy.add(c[1]); dx.add(m.cornersPx[k][0] + 0.5); dy.add(m.cornersPx[k][1] + 0.5)
        }
        val hm = Homography.fit(sx.toDoubleArray(), sy.toDoubleArray(), dx.toDoubleArray(), dy.toDoubleArray()) ?: return null
        val f = assumedFocalOverWidth * w
        val cx = w / 2.0; val cy = hgt / 2.0
        // K^-1 * H, columns m1, m2, m3
        fun col(c: Int) = doubleArrayOf((hm[c] - cx * hm[6 + c]) / f, (hm[3 + c] - cy * hm[6 + c]) / f, hm[6 + c])
        val m1 = col(0); val m2 = col(1); val m3 = col(2)
        val lambda = 2.0 / (norm(m1) + norm(m2))
        if (!lambda.isFinite() || lambda <= 0.0) return null
        var r1 = m1.map { it * lambda }.toDoubleArray(); var r2 = m2.map { it * lambda }.toDoubleArray()
        var t = m3.map { it * lambda }.toDoubleArray()
        if (t[2] < 0) { r1 = neg(r1); r2 = neg(r2); t = neg(t) } // board must be in front of the camera
        if (!(t[2] > 0) || !t.all { it.isFinite() }) return null // also rejects NaN
        r1 = scale(r1, 1 / norm(r1))
        val d = dot(r1, r2)
        r2 = r2.indices.map { r2[it] - d * r1[it] }.toDoubleArray()
        r2 = scale(r2, 1 / norm(r2))
        val r3 = cross(r1, r2)
        // reprojection RMS under the assumed camera (t in mm here)
        var sse = 0.0
        for (i in sx.indices) {
            val x = r1[0] * sx[i] + r2[0] * sy[i] + t[0]; val y = r1[1] * sx[i] + r2[1] * sy[i] + t[1]; val z = r1[2] * sx[i] + r2[2] * sy[i] + t[2]
            val u = f * x / z + cx; val v = f * y / z + cy
            sse += (u - dx[i]) * (u - dx[i]) + (v - dy[i]) * (v - dy[i])
        }
        val rms = sqrt(sse / sx.size)
        val q = quaternion(r1, r2, r3)
        val nums = doubleArrayOf(rms, f, cx, cy, t[0], t[1], t[2], q[0], q[1], q[2], q[3])
        if (!nums.all { it.isFinite() }) return null // never emit a NaN/Inf pose or residual
        val pose = Pose3(t[0] / 1000.0, t[1] / 1000.0, t[2] / 1000.0, q[0], q[1], q[2], q[3])
        val cam = CameraModel(w, hgt, f, f, cx, cy, calibrated = false, cameraId = cameraId)
        return BoardDetection(markers, cam, PoseEstimate(pose, PoseSource.MARKER_PNP, sigma = null), rms)
    }

    private fun norm(a: DoubleArray) = sqrt(dot(a, a))
    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun neg(a: DoubleArray) = doubleArrayOf(-a[0], -a[1], -a[2])
    private fun scale(a: DoubleArray, s: Double) = doubleArrayOf(a[0] * s, a[1] * s, a[2] * s)
    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    /** Rotation matrix with columns c1,c2,c3 to quaternion (x,y,z,w). */
    private fun quaternion(c1: DoubleArray, c2: DoubleArray, c3: DoubleArray): DoubleArray {
        val m00 = c1[0]; val m10 = c1[1]; val m20 = c1[2]
        val m01 = c2[0]; val m11 = c2[1]; val m21 = c2[2]
        val m02 = c3[0]; val m12 = c3[1]; val m22 = c3[2]
        val tr = m00 + m11 + m22
        return when {
            tr > 0 -> { val s = sqrt(tr + 1) * 2; doubleArrayOf((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25 * s) }
            m00 > m11 && m00 > m22 -> { val s = sqrt(1 + m00 - m11 - m22) * 2; doubleArrayOf(0.25 * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s) }
            m11 > m22 -> { val s = sqrt(1 + m11 - m00 - m22) * 2; doubleArrayOf((m01 + m10) / s, 0.25 * s, (m12 + m21) / s, (m02 - m20) / s) }
            else -> { val s = sqrt(1 + m22 - m00 - m11) * 2; doubleArrayOf((m02 + m20) / s, (m12 + m21) / s, 0.25 * s, (m10 - m01) / s) }
        }
    }

    private companion object {
        const val MIN_RADIUS = 4
        const val MIN_AREA = 120
        const val MIN_SIDE_PX = 20.0
        const val THRESH_OFFSET = 8.0
        const val MIN_CONTRAST = 50.0
    }
}

