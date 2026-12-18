package io.github.bearyjd.metrologie.perception.shape

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One tap on the photo, in picture pixels (x to the right, y down). Raw input of record (ADR-0018 decision 1). */
public data class TapPoint(val x: Double, val y: Double)

/** Why a list of taps is not an outline. [message] is the plain text for the user. */
public enum class OutlineRefusal(public val message: String) {
    BAD_PICTURE_SIZE("The picture has no size, so the points cannot be placed on it."),
    TOO_FEW_POINTS("Tap at least three different points to make an outline."),
    TOO_MANY_POINTS("That is more than ${OutlineFromTaps.MAX_VERTICES} points. Remove some; an outline needs only its corners."),
    POINT_OUTSIDE_PICTURE("A point is outside the picture. Move it back onto the picture."),
    REPEATED_POINT("Two points that are not neighbours sit on the same spot. Move or remove one of them."),
    ALL_ON_ONE_LINE("The points lie on one line, so they enclose nothing. Tap the corners going around the object."),
    EDGE_TOO_SHORT("Two neighbouring points are too close together to tell apart. Move one of them or remove it."),
    DOUBLES_BACK("The outline doubles back on itself at one point. Move that point or remove it."),
    SELF_CROSSING("The outline crosses itself. Tap the points in order, going around the object once."),
    AREA_TOO_SMALL("The outline is too small in the picture. Move closer, or tap the object's outer corners."),
}

/** Why a tap was left out of the outline's vertices. The tap itself is kept in [TapOutline.taps]. */
public enum class DroppedTapReason { SAME_SPOT_AS_NEIGHBOUR, ON_A_STRAIGHT_LINE }

public data class DroppedTap(val tapIndex: Int, val reason: DroppedTapReason)

/**
 * A closed, simple polygon made from taps (ADR-0018 decisions 1 and 9). Immutable; an edit makes a new value.
 *
 * [taps] are exactly what was tapped, in tap order. [vertices] are the corners kept from them, clockwise on screen (y down), starting
 * at the first tap that was kept. Edge i runs from vertex i to vertex i + 1 (the last edge closes the outline). Everything here is in
 * picture pixels: an outline has no size until confirmed caliper readings give it one (OutlineScale, BoxFromTaps).
 */
public class TapOutline internal constructor(
    public val taps: List<TapPoint>,
    public val imageWidth: Int,
    public val imageHeight: Int,
    public val vertices: List<TapPoint>,
    /** For each vertex, the index of the tap it came from. */
    public val tapIndexOfVertex: List<Int>,
    public val droppedTaps: List<DroppedTap>,
    /** True when the taps went anticlockwise on screen and the vertex order was turned round. */
    public val reversed: Boolean,
) {
    public val edgeCount: Int get() = vertices.size
    public fun edgeStart(edge: Int): TapPoint = vertices[edge]
    public fun edgeEnd(edge: Int): TapPoint = vertices[(edge + 1) % vertices.size]
    public fun edgeLengthPx(edge: Int): Double = dist(edgeStart(edge), edgeEnd(edge))
    public val areaPx: Double get() = abs(signedArea2(vertices)) / 2

    /**
     * Every tap that was made between vertex [fromVertex] and vertex [toVertex] going round the outline in vertex order, both ends
     * left out: the vertices in between and the taps left out of the vertices ([droppedTaps]). A tap left out as lying "on a
     * straight line" bent the outline by less than [OutlineFromTaps.STRAIGHT_LINE_DEG], which on a long edge can still be far
     * from the edge, so whoever calls an edge straight has to look at these.
     */
    internal fun tapsBetween(fromVertex: Int, toVertex: Int): List<TapPoint> {
        val from = tapIndexOfVertex[fromVertex]; val to = tapIndexOfVertex[toVertex]
        val step = if (reversed) taps.size - 1 else 1
        val between = ArrayList<TapPoint>()
        var i = (from + step) % taps.size
        while (i != to && i != from) { between += taps[i]; i = (i + step) % taps.size }
        return between
    }
}

public sealed interface OutlineResult {
    public data class Ok(val outline: TapOutline) : OutlineResult
    public data class Refused(val reason: OutlineRefusal, val message: String = reason.message) : OutlineResult
}

/** Why an edit of the tap list was not made. */
public enum class TapEditRefusal(public val message: String) {
    NO_SUCH_POINT("There is no such point to change."),
    NOT_ON_THE_PICTURE("That spot is not a place on the picture."),
    TOO_MANY_POINTS("That would be more than ${OutlineFromTaps.MAX_VERTICES} points. Remove one first."),
}

public sealed interface TapEdit {
    /** The new tap list. The list passed in is untouched, so keeping it is the undo. */
    public data class Done(val taps: List<TapPoint>) : TapEdit
    public data class Refused(val reason: TapEditRefusal, val message: String = reason.message) : TapEdit
}

/**
 * Turns ordered taps on a photo into a polygon outline and edits the tap list (ADR-0018, step F2). Pure functions, no exceptions for
 * bad input: every refusal is an [OutlineRefusal] with a plain message.
 *
 * All tolerances below are ASSUMED. None has been tried on a real photo or a real finger (ADR-0018 "Open questions").
 */
public object OutlineFromTaps {
    public const val MIN_VERTICES: Int = 3

    /** ASSUMED cap (ADR-0018 decision 9 leaves it open): enough for a box with tapped corner arcs and for a many-cornered part. */
    public const val MAX_VERTICES: Int = 64

    /** ASSUMED: neighbouring taps closer than this fraction of the picture's longer side count as one spot (a double tap). */
    public const val SAME_SPOT_FRACTION: Double = 0.001

    /** ASSUMED: an edge shorter than this fraction of the picture's longer side is refused as too short to tell its ends apart. */
    public const val MIN_EDGE_FRACTION: Double = 0.005

    /** ASSUMED: an outline covering less than this fraction of the picture is refused. */
    public const val MIN_AREA_FRACTION: Double = 0.001

    /** ASSUMED: a point where the outline bends by less than this is taken to lie on a straight edge and is not a corner. */
    public const val STRAIGHT_LINE_DEG: Double = 3.0

    /**
     * Validates [taps] (picture pixels, in the order tapped, going round the object in either direction) and builds the outline.
     * Neighbouring taps on the same spot are merged and taps on a straight line between their neighbours are left out of the
     * vertices; both are listed in [TapOutline.droppedTaps] and stay in [TapOutline.taps].
     *
     * "On a straight line" is a test of the bend only ([STRAIGHT_LINE_DEG]), not of distance: a tap in the middle of a 3000 px
     * edge can be about 39 px off it and still bend by less than 3 degrees, and of many taps along a shallow curve all but one
     * can be left out one after the other. The outline's vertices therefore do not show that an edge is straight;
     * [BoxFit.classify] tests every tap between a side's ends against the side ([TapOutline.tapsBetween]).
     */
    public fun build(taps: List<TapPoint>, imageWidth: Int, imageHeight: Int): OutlineResult {
        if (imageWidth <= 0 || imageHeight <= 0) return refuse(OutlineRefusal.BAD_PICTURE_SIZE)
        if (taps.size > MAX_VERTICES) return refuse(OutlineRefusal.TOO_MANY_POINTS)
        if (taps.any { !onPicture(it, imageWidth, imageHeight) }) return refuse(OutlineRefusal.POINT_OUTSIDE_PICTURE)
        val longer = max(imageWidth, imageHeight).toDouble()
        val sameSpot = SAME_SPOT_FRACTION * longer
        val dropped = ArrayList<DroppedTap>()

        // 1. Merge neighbouring taps on the same spot (the first of a run is kept; the run may wrap round the end).
        var kept = ArrayList<Int>()
        for (i in taps.indices) {
            if (kept.isNotEmpty() && dist(taps[kept.last()], taps[i]) <= sameSpot) dropped += DroppedTap(i, DroppedTapReason.SAME_SPOT_AS_NEIGHBOUR) else kept += i
        }
        while (kept.size > 1 && dist(taps[kept.first()], taps[kept.last()]) <= sameSpot) dropped += DroppedTap(kept.removeAt(kept.size - 1), DroppedTapReason.SAME_SPOT_AS_NEIGHBOUR)
        if (kept.size < MIN_VERTICES) return refuse(OutlineRefusal.TOO_FEW_POINTS)

        // 2. The same spot tapped twice with other points in between cannot be part of a simple outline.
        for (a in kept.indices) for (b in a + 1 until kept.size) if (dist(taps[kept[a]], taps[kept[b]]) <= sameSpot) return refuse(OutlineRefusal.REPEATED_POINT)

        // 3. Leave out points on a straight line between their neighbours, then refuse a point where the outline doubles back.
        var changed = true
        while (changed && kept.size >= MIN_VERTICES) {
            changed = false
            for (k in kept.indices) {
                val p = taps[kept[(k + kept.size - 1) % kept.size]]; val q = taps[kept[k]]; val r = taps[kept[(k + 1) % kept.size]]
                if (bendDeg(p, q, r) < STRAIGHT_LINE_DEG) {
                    dropped += DroppedTap(kept[k], DroppedTapReason.ON_A_STRAIGHT_LINE)
                    kept = ArrayList(kept.filterIndexed { i, _ -> i != k })
                    changed = true
                    break
                }
            }
        }
        if (kept.size < MIN_VERTICES) return refuse(OutlineRefusal.ALL_ON_ONE_LINE)

        var v = kept.map { taps[it] }
        val n = v.size
        for (i in 0 until n) if (bendDeg(v[(i + n - 1) % n], v[i], v[(i + 1) % n]) > 180.0 - STRAIGHT_LINE_DEG) return refuse(if (n == MIN_VERTICES) OutlineRefusal.ALL_ON_ONE_LINE else OutlineRefusal.DOUBLES_BACK)
        val minEdge = MIN_EDGE_FRACTION * longer
        for (i in 0 until n) if (dist(v[i], v[(i + 1) % n]) < minEdge) return refuse(OutlineRefusal.EDGE_TOO_SHORT)

        // 4. Simple: no two edges that are not neighbours may touch or cross.
        for (i in 0 until n) for (j in i + 1 until n) {
            if (j == i + 1 || (i == 0 && j == n - 1)) continue
            if (segmentsTouch(v[i], v[(i + 1) % n], v[j], v[(j + 1) % n])) return refuse(OutlineRefusal.SELF_CROSSING)
        }

        val area2 = signedArea2(v)
        if (abs(area2) / 2 < MIN_AREA_FRACTION * imageWidth.toDouble() * imageHeight) return refuse(OutlineRefusal.AREA_TOO_SMALL)

        // 5. One orientation: clockwise on screen (y down), the same rule as PhoneFrame.fromCorners; the first vertex stays first.
        val reversed = area2 < 0
        if (reversed) { v = listOf(v[0]) + v.drop(1).reversed(); kept = ArrayList(listOf(kept[0]) + kept.drop(1).reversed()) }
        return OutlineResult.Ok(TapOutline(taps.toList(), imageWidth, imageHeight, v, kept.toList(), dropped.sortedBy { it.tapIndex }, reversed))
    }

    /** Moves tap [index] to [to]. */
    public fun move(taps: List<TapPoint>, index: Int, to: TapPoint): TapEdit {
        if (index !in taps.indices) return TapEdit.Refused(TapEditRefusal.NO_SUCH_POINT)
        if (!finite(to)) return TapEdit.Refused(TapEditRefusal.NOT_ON_THE_PICTURE)
        return TapEdit.Done(taps.toMutableList().also { it[index] = to })
    }

    /**
     * Adds [at] between tap [edge] and the tap after it (the last edge is the closing one). [at] is stored as given; it is not pulled
     * onto the edge, so a point tapped next to an edge becomes a new corner there.
     */
    public fun insertOnEdge(taps: List<TapPoint>, edge: Int, at: TapPoint): TapEdit {
        if (edge !in taps.indices) return TapEdit.Refused(TapEditRefusal.NO_SUCH_POINT)
        if (!finite(at)) return TapEdit.Refused(TapEditRefusal.NOT_ON_THE_PICTURE)
        if (taps.size >= MAX_VERTICES) return TapEdit.Refused(TapEditRefusal.TOO_MANY_POINTS)
        return TapEdit.Done(taps.toMutableList().also { it.add(edge + 1, at) })
    }

    /** Removes tap [index]. The result may have too few points for an outline; [build] says so. */
    public fun delete(taps: List<TapPoint>, index: Int): TapEdit {
        if (index !in taps.indices) return TapEdit.Refused(TapEditRefusal.NO_SUCH_POINT)
        return TapEdit.Done(taps.filterIndexed { i, _ -> i != index })
    }

    /** The edge of the tap list (tap i to tap i + 1, closing) nearest to [p], for "insert a point here"; null with fewer than two taps. */
    public fun nearestEdge(taps: List<TapPoint>, p: TapPoint): Int? {
        if (taps.size < 2) return null
        return taps.indices.minByOrNull { distToSegment(p, taps[it], taps[(it + 1) % taps.size]) }
    }

    private fun refuse(r: OutlineRefusal) = OutlineResult.Refused(r)
    private fun finite(p: TapPoint) = p.x.isFinite() && p.y.isFinite()
    private fun onPicture(p: TapPoint, w: Int, h: Int) = finite(p) && p.x >= 0 && p.y >= 0 && p.x <= w && p.y <= h
}

internal fun dist(a: TapPoint, b: TapPoint): Double = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

/** Twice the signed area; positive when the points go clockwise on screen (y down). */
internal fun signedArea2(v: List<TapPoint>): Double {
    var s = 0.0
    for (i in v.indices) { val a = v[i]; val b = v[(i + 1) % v.size]; s += a.x * b.y - b.x * a.y }
    return s
}

internal fun cross(a: TapPoint, b: TapPoint, c: TapPoint): Double = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)

/** How far the path p to q to r turns at q, in degrees: 0 is straight on, 180 is straight back. */
internal fun bendDeg(p: TapPoint, q: TapPoint, r: TapPoint): Double {
    val ax = q.x - p.x; val ay = q.y - p.y; val bx = r.x - q.x; val by = r.y - q.y
    return atan2(abs(ax * by - ay * bx), ax * bx + ay * by) * 180 / PI
}

internal fun distToSegment(p: TapPoint, a: TapPoint, b: TapPoint): Double {
    val dx = b.x - a.x; val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    val t = if (len2 <= 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
    return dist(p, TapPoint(a.x + t * dx, a.y + t * dy))
}

/** True when segment ab and segment cd share at least one point (crossing, touching or lying on each other). */
internal fun segmentsTouch(a: TapPoint, b: TapPoint, c: TapPoint, d: TapPoint): Boolean {
    fun sign(x: Double) = if (x > 0) 1 else if (x < 0) -1 else 0
    fun within(p: TapPoint, q: TapPoint, r: TapPoint) = min(p.x, q.x) <= r.x && r.x <= max(p.x, q.x) && min(p.y, q.y) <= r.y && r.y <= max(p.y, q.y)
    val o1 = sign(cross(a, b, c)); val o2 = sign(cross(a, b, d)); val o3 = sign(cross(c, d, a)); val o4 = sign(cross(c, d, b))
    if (o1 != o2 && o3 != o4) return true
    return (o1 == 0 && within(a, b, c)) || (o2 == 0 && within(a, b, d)) || (o3 == 0 && within(c, d, a)) || (o4 == 0 && within(c, d, b))
}
