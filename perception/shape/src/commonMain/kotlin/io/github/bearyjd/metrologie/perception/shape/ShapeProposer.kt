package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Proposes templates from one grey-level photo of a part (ADR-0013, docs/PHOTO_ASSISTED_TEMPLATES.md).
 *
 * Shape only: no scale, so no sizes. The output is a *proposal*; it is never a measurement and never starts a project by itself.
 * Every rule and threshold below is a HYPOTHESIS until the experiment in the design doc has run.
 */
public data class TemplateProposal(
    val templateId: String,
    /** 0..1, ordering only; not a probability. */
    val score: Double,
    /** Plain-language reason, shown to the user. */
    val reason: String,
    /** Suggested discrete choices (for example hole counts), empty when unknown. */
    val discrete: Map<String, Int> = emptyMap(),
)

public data class ShapeAnalysis(
    val proposals: List<TemplateProposal>,
    /** Why no proposal was made, or a caveat; null when the analysis was clean. */
    val note: String?,
)

/** Rough, photo-derived sizes in mm: long and short side of the part's oriented box and round-hole diameters. HYPOTHESIS uncertainty policy. */
public data class RoughSizes(val lengthMm: Double, val widthMm: Double, val holeDiametersMm: List<Double>, val uncertaintyMm: Double)

public object ShapeProposer {
    private const val MIN_PART_FRACTION = 0.02
    private const val MAX_PART_FRACTION = 0.85

    /** [gray] is row-major, 0..255, [width] x [height]. */
    public fun propose(gray: ByteArray, width: Int, height: Int): ShapeAnalysis {
        require(width > 0 && height > 0 && gray.size == width * height) { "gray must be width*height" }
        val mask = segment(gray, width, height) ?: return ShapeAnalysis(emptyList(), "No clear part found against the background.")
        val part = largestComponent(mask, width, height)
        val total = width.toDouble() * height
        if (part.area < MIN_PART_FRACTION * total) return ShapeAnalysis(emptyList(), "The part looks too small in the picture.")
        if (part.area > MAX_PART_FRACTION * total) return ShapeAnalysis(emptyList(), "The part fills the whole picture; step back so the background shows.")
        val m = measure(part, width, height)
        return ShapeAnalysis(rank(m), if (m.touchesBorder) "The part touches the edge of the picture; the suggestion may be wrong." else null)
    }

    /**
     * Rough sizes from a rectified top-down image at a known scale. ESTIMATED priors, source VISION (ADR-0013): the scale is the nominal
     * print scale and anything above the paper looks larger (parallax), so treat [uncertaintyMm] as a floor, not a bound.
     */
    public fun roughSizes(gray: ByteArray, width: Int, height: Int, pxPerMm: Double): RoughSizes? {
        require(width > 0 && height > 0 && gray.size == width * height && pxPerMm > 0)
        val mask = segment(gray, width, height) ?: return null
        val part = largestComponent(mask, width, height)
        if (part.area < MIN_PART_FRACTION * width * height || part.area > MAX_PART_FRACTION * width * height) return null
        val m = measure(part, width, height)
        if (m.touchesBorder) return null // cut off by the stage edge: the extents would be too small
        val long = m.longPx / pxPerMm; val short = m.shortPx / pxPerMm
        return RoughSizes(
            lengthMm = long, widthMm = short,
            holeDiametersMm = m.holes.filter { it.aspect <= 1.5 }.map { 2 * sqrt(it.area / kotlin.math.PI) / pxPerMm },
            uncertaintyMm = max(2.0, 0.06 * long),
        )
    }

    // ------------------------------------------------------------------ segmentation

    /** Foreground mask by Otsu threshold, polarity chosen so the border is background. Null if the picture has no two-level structure. */
    internal fun segment(gray: ByteArray, w: Int, h: Int): BooleanArray? {
        val hist = IntArray(256)
        for (b in gray) hist[b.toInt() and 0xFF]++
        val n = gray.size.toDouble()
        var sumAll = 0.0
        for (i in 0 until 256) sumAll += i * hist[i].toDouble()
        var wB = 0.0
        var sumB = 0.0
        var best = -1.0
        var thr = 128
        for (t in 0 until 256) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = n - wB
            if (wF == 0.0) break
            sumB += t * hist[t].toDouble()
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; thr = t }
        }
        val varAll = run { var s = 0.0; for (i in 0 until 256) s += hist[i] * (i - sumAll / n) * (i - sumAll / n); s / n }
        if (varAll < 100.0 || best / (n * n) < 0.25 * varAll) return null // too flat to separate (HYPOTHESIS thresholds)
        val dark = BooleanArray(gray.size) { (gray[it].toInt() and 0xFF) <= thr }
        var borderDark = 0
        var borderCount = 0
        for (x in 0 until w) { if (dark[x]) borderDark++; if (dark[(h - 1) * w + x]) borderDark++; borderCount += 2 }
        for (y in 1 until h - 1) { if (dark[y * w]) borderDark++; if (dark[y * w + w - 1]) borderDark++; borderCount += 2 }
        // The border is mostly background: if it is mostly dark, the part is the light side.
        return if (borderDark * 2 > borderCount) BooleanArray(dark.size) { !dark[it] } else dark
    }

    internal class Component(val pixels: IntArray, val area: Int)

    internal fun largestComponent(mask: BooleanArray, w: Int, h: Int): Component {
        val seen = BooleanArray(mask.size)
        var best = IntArray(0)
        val queue = IntArray(mask.size)
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            while (head < tail) {
                val p = queue[head++]
                val x = p % w
                val y = p / w
                if (x > 0 && mask[p - 1] && !seen[p - 1]) { seen[p - 1] = true; queue[tail++] = p - 1 }
                if (x < w - 1 && mask[p + 1] && !seen[p + 1]) { seen[p + 1] = true; queue[tail++] = p + 1 }
                if (y > 0 && mask[p - w] && !seen[p - w]) { seen[p - w] = true; queue[tail++] = p - w }
                if (y < h - 1 && mask[p + w] && !seen[p + w]) { seen[p + w] = true; queue[tail++] = p + w }
            }
            if (tail > best.size) best = queue.copyOf(tail)
        }
        return Component(best, best.size)
    }

    // ------------------------------------------------------------------ measurements

    internal class Hole(val area: Int, val cx: Double, val cy: Double, val aspect: Double)

    internal class Measures(
        val extent: Double,        // area / oriented bounding-box area; rectangle ~1, circle ~0.785
        val solidity: Double,      // area / convex-hull area; L ~0.75, convex shapes ~1
        val aspect: Double,        // long / short side of the oriented box
        val holes: List<Hole>,
        val widthSteps: Int,       // distinct widths along the long axis
        val touchesBorder: Boolean,
        val holeNx: Int,
        val holeNy: Int,
        val longPx: Double = 0.0,
        val shortPx: Double = 0.0,
    )

    private fun measure(part: Component, w: Int, h: Int): Measures {
        val n = part.area.toDouble()
        var mx = 0.0; var my = 0.0
        for (p in part.pixels) { mx += p % w; my += p / w }
        mx /= n; my /= n
        // Minimum-area oriented box by angle sweep (a square or disc has no stable principal axis).
        fun boxArea(deg: Double): Double {
            val t = deg * kotlin.math.PI / 180
            val cc = kotlin.math.cos(t); val ss = kotlin.math.sin(t)
            var u0 = Double.MAX_VALUE; var u1 = -Double.MAX_VALUE; var v0 = Double.MAX_VALUE; var v1 = -Double.MAX_VALUE
            for (p in part.pixels) {
                val dx = p % w - mx; val dy = p / w - my
                val u = dx * cc + dy * ss; val v = -dx * ss + dy * cc
                if (u < u0) u0 = u; if (u > u1) u1 = u; if (v < v0) v0 = v; if (v > v1) v1 = v
            }
            return (u1 - u0 + 1) * (v1 - v0 + 1)
        }
        // Coarse 3 degree sweep, then 0.5 degree refinement around the best step (an off-angle box is always too large).
        var bestDeg = 0.0; var bestArea = Double.MAX_VALUE
        var a = 0.0
        while (a < 90.0) { val ar = boxArea(a); if (ar < bestArea - 1e-9) { bestArea = ar; bestDeg = a }; a += 3.0 }
        val coarse = bestDeg
        a = coarse - 2.5
        while (a <= coarse + 2.5 + 1e-9) { val ar = boxArea(a); if (ar < bestArea - 1e-9) { bestArea = ar; bestDeg = a }; a += 0.5 }
        val theta = bestDeg * kotlin.math.PI / 180
        val c = kotlin.math.cos(theta); val s = kotlin.math.sin(theta)
        var minU = Double.MAX_VALUE; var maxU = -Double.MAX_VALUE; var minV = Double.MAX_VALUE; var maxV = -Double.MAX_VALUE
        var touches = false
        val inPart = BooleanArray(w * h)
        for (p in part.pixels) {
            inPart[p] = true
            val x = p % w; val y = p / w
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) touches = true
            val u = (x - mx) * c + (y - my) * s
            val v = -(x - mx) * s + (y - my) * c
            minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
        }
        val lu = maxU - minU + 1; val lv = maxV - minV + 1
        val aspect = max(lu, lv) / min(lu, lv)
        val holes = findHoles(inPart, part, w, h, mx, my, c, s)
        // Outline metrics use the area with the holes filled, so a hole does not make a rectangle or disc look concave.
        val filled = n + holes.sumOf { it.area }
        val extent = filled / (lu * lv)
        val solidity = min(1.0, filled / hullArea(part.pixels, w))
        // widths along the long axis: bin the long coordinate, take the cross extent per bin.
        val longIsU = lu >= lv
        val bins = 24
        val lo = if (longIsU) minU else minV
        val span = if (longIsU) lu else lv
        val bMin = DoubleArray(bins) { Double.MAX_VALUE }; val bMax = DoubleArray(bins) { -Double.MAX_VALUE }
        for (p in part.pixels) {
            val x = p % w; val y = p / w
            val u = (x - mx) * c + (y - my) * s
            val v = -(x - mx) * s + (y - my) * c
            val along = if (longIsU) u else v
            val across = if (longIsU) v else u
            val b = (((along - lo) / span) * bins).toInt().coerceIn(0, bins - 1)
            bMin[b] = min(bMin[b], across); bMax[b] = max(bMax[b], across)
        }
        val widths = (0 until bins).filter { bMax[it] >= bMin[it] }.map { bMax[it] - bMin[it] + 1 }
        val widest = widths.maxOrNull() ?: 1.0
        val steps = distinctLevels(widths.map { it / widest }, 0.12)
        val (nx, ny) = holeGrid(holes, lo = 0.0, tol = sqrt(n) * 0.06)
        return Measures(extent, solidity, aspect, holes, steps, touches, nx, ny, longPx = max(lu, lv), shortPx = min(lu, lv))
    }

    private fun distinctLevels(values: List<Double>, tol: Double): Int {
        val levels = mutableListOf<Double>()
        for (v in values.sorted()) if (levels.isEmpty() || v - levels.last() > tol) levels += v
        return levels.size
    }

    private fun holeGrid(holes: List<Hole>, @Suppress("UNUSED_PARAMETER") lo: Double, tol: Double): Pair<Int, Int> {
        if (holes.isEmpty()) return 0 to 0
        fun clusters(v: List<Double>) = distinctLevels(v, tol)
        val a = clusters(holes.map { it.cx }); val b = clusters(holes.map { it.cy })
        return max(a, 1) to max(b, 1)
    }

    /** Background pixels not connected to the picture border, inside the part's pixels' bounding region. */
    private fun findHoles(inPart: BooleanArray, part: Component, w: Int, h: Int, mx: Double, my: Double, c: Double, s: Double): List<Hole> {
        var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
        for (p in part.pixels) { val x = p % w; val y = p / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        val seen = BooleanArray(w * h)
        val holes = mutableListOf<Hole>()
        val queue = IntArray(w * h)
        val minHole = max(6.0, part.area * 0.004)
        for (yy in y0..y1) for (xx in x0..x1) {
            val start = yy * w + xx
            if (inPart[start] || seen[start]) continue
            var head = 0; var tail = 0
            queue[tail++] = start; seen[start] = true
            var open = false
            var su = 0.0; var sv = 0.0
            var bx0 = Double.MAX_VALUE; var bx1 = -Double.MAX_VALUE; var by0 = Double.MAX_VALUE; var by1 = -Double.MAX_VALUE
            while (head < tail) {
                val p = queue[head++]
                val x = p % w; val y = p / w
                val hu = (x - mx) * c + (y - my) * s
                val hv = -(x - mx) * s + (y - my) * c
                su += hu; sv += hv
                bx0 = min(bx0, hu); bx1 = max(bx1, hu); by0 = min(by0, hv); by1 = max(by1, hv)
                if (x <= x0 || x >= x1 || y <= y0 || y >= y1) open = true
                if (x > 0 && !inPart[p - 1] && !seen[p - 1]) { seen[p - 1] = true; queue[tail++] = p - 1 }
                if (x < w - 1 && !inPart[p + 1] && !seen[p + 1]) { seen[p + 1] = true; queue[tail++] = p + 1 }
                if (y > 0 && !inPart[p - w] && !seen[p - w]) { seen[p - w] = true; queue[tail++] = p - w }
                if (y < h - 1 && !inPart[p + w] && !seen[p + w]) { seen[p + w] = true; queue[tail++] = p + w }
            }
            if (!open && tail >= minHole) {
                val bw = bx1 - bx0 + 1; val bh = by1 - by0 + 1
                holes += Hole(tail, su / tail, sv / tail, max(bw, bh) / min(bw, bh))
            }
        }
        return holes
    }

    private fun hullArea(pixels: IntArray, w: Int): Double {
        // Hull of pixel corners via monotone chain on the pixel centres (area of centres; +perimeter correction is negligible for ranking).
        val pts = pixels.map { (it % w).toLong() * 100000 + (it / w) }.distinct().sorted()
        val xs = pts.map { it / 100000 }; val ys = pts.map { it % 100000 }
        fun cross(o: Int, a: Int, b: Int) = (xs[a] - xs[o]) * (ys[b] - ys[o]) - (ys[a] - ys[o]) * (xs[b] - xs[o])
        val hull = IntArray(2 * pts.size); var k = 0
        for (i in pts.indices) { while (k >= 2 && cross(hull[k - 2], hull[k - 1], i) <= 0) k--; hull[k++] = i }
        val t = k + 1
        for (i in pts.size - 2 downTo 0) { while (k >= t && cross(hull[k - 2], hull[k - 1], i) <= 0) k--; hull[k++] = i }
        var a = 0.0
        for (i in 0 until k - 1) a += xs[hull[i]].toDouble() * ys[hull[i + 1]] - xs[hull[i + 1]].toDouble() * ys[hull[i]]
        // Pixels are areas, not points: add half the hull perimeter + 1 to count the pixel footprint.
        var per = 0.0
        for (i in 0 until k - 1) { val dx = (xs[hull[i + 1]] - xs[hull[i]]).toDouble(); val dy = (ys[hull[i + 1]] - ys[hull[i]]).toDouble(); per += sqrt(dx * dx + dy * dy) }
        return max(1.0, abs(a) / 2 + per / 2 + 1)
    }

    // ------------------------------------------------------------------ rules

    internal fun rank(m: Measures): List<TemplateProposal> {
        val out = mutableListOf<TemplateProposal>()
        val rect = m.extent > 0.85 && m.solidity > 0.93
        val round = m.aspect < 1.2 && m.extent in 0.70..0.84 && m.solidity > 0.93
        val lShape = m.solidity in 0.55..0.88 && m.extent in 0.40..0.80
        val slots = m.holes.count { it.aspect > 1.8 }
        val rounds = m.holes.count { it.aspect <= 1.5 }
        if (rect || round) { /* base shapes below */ }
        if (rect && slots >= 1) out += TemplateProposal("slot_plate", 0.85, "A rectangle with a long narrow opening.")
        if (rect && rounds >= 1) {
            val nx = m.holeNx.coerceIn(1, 6); val ny = m.holeNy.coerceIn(1, 6)
            out += TemplateProposal("plate_rect_holes", 0.8 + 0.02 * min(rounds, 5), "A rectangle with $rounds round hole${if (rounds == 1) "" else "s"}.", mapOf("nx" to nx, "ny" to ny))
        }
        if (round && m.holes.size == 1) out += TemplateProposal("cylinder_hollow", 0.8, "A circle with one hole in the middle, seen from the end.")
        if (round && m.holes.isEmpty()) out += TemplateProposal("cylinder", 0.8, "A plain circle, seen from the end.")
        if (rect && m.holes.isEmpty()) {
            if (m.aspect > 3.0 && m.widthSteps >= 2) out += TemplateProposal("stepped_shaft", 0.7, "Long, with different widths along its length.")
            out += TemplateProposal("block", if (m.aspect > 2.5) 0.55 else 0.75, "A plain rectangle with no holes.")
            if (m.aspect > 1.8) out += TemplateProposal("cylinder", 0.45, "Could be a round bar seen from the side.")
        }
        if (m.aspect > 3.0 && m.widthSteps >= 2 && !rect) out += TemplateProposal("stepped_shaft", 0.8, "Long, with different widths along its length.")
        if (lShape && m.holes.isEmpty()) out += TemplateProposal("l_bracket", 0.75, "An outline with a notch, like an L.")
        if (lShape && m.holes.isNotEmpty()) out += TemplateProposal("l_bracket", 0.6, "An outline with a notch, like an L, and holes.")
        return out.groupBy { it.templateId }.map { (_, v) -> v.maxBy { it.score } }.sortedByDescending { it.score }.take(3)
    }
}
