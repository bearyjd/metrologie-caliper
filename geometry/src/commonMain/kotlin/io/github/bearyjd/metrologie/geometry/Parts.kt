package io.github.bearyjd.metrologie.geometry

/** Circular through-hole in a plate, centre in plate coordinates (origin at the plate's lower-left corner). */
public data class HoleSpec(val cx: Double, val cy: Double, val diameter: Double)

/** Through slot (stadium) between two end-circle centres. */
public data class SlotSpec(val ax: Double, val ay: Double, val bx: Double, val by: Double, val width: Double)

/**
 * Mesh builders for the MVP shapes. Convention (shared with the export scripts): the part's lower-left-bottom
 * corner is the origin for prismatic parts; a cylinder has its axis on z with its base at z = 0, centred on x = y = 0.
 * Circles are inscribed polygons whose chord error is at most [chordTol] mm.
 */
public object Parts {
    public const val DEFAULT_CHORD_TOL: Double = 0.005

    public fun block(l: Double, w: Double, h: Double): Mesh = Extrude.extrude(Profile(Profiles.rect(0.0, 0.0, l, w)), h)

    /**
     * Cylinder of diameter [d] and length [len], optionally with a coaxial bore of diameter [bore]. The bore goes through,
     * or with [boreDepth] is blind: it opens at the top face z = [len] and has a flat floor.
     */
    public fun cylinder(d: Double, len: Double, bore: Double? = null, chordTol: Double = DEFAULT_CHORD_TOL, boreDepth: Double? = null): Mesh {
        if (bore == null) {
            if (boreDepth != null) throw GeometryException("a bore depth needs a bore")
            return Extrude.extrude(Profile(Profiles.circle(0.0, 0.0, d / 2, chordTol)), len)
        }
        if (!(bore > 0 && bore < d)) throw GeometryException("bore must satisfy 0 < bore < d")
        if (!(len > 0.0)) throw GeometryException("height must be positive")
        if (boreDepth != null && !(boreDepth > 0 && boreDepth < len)) throw GeometryException("bore depth must satisfy 0 < depth < len")
        val outer = d / 2
        val inner = bore / 2
        val meridian = if (boreDepth == null) {
            listOf(Vec2(inner, 0.0), Vec2(outer, 0.0), Vec2(outer, len), Vec2(inner, len))
        } else {
            val floor = len - boreDepth
            listOf(Vec2(0.0, 0.0), Vec2(outer, 0.0), Vec2(outer, len), Vec2(inner, len), Vec2(inner, floor), Vec2(0.0, floor))
        }
        return Revolve.revolve(meridian, Profiles.circle(0.0, 0.0, outer, chordTol).map { Vec2(it.x / outer, it.y / outer) })
    }

    /**
     * Shaft on the z axis made of coaxial steps, the first one from z = 0, each with its own diameter and length.
     * Neighbours must differ in diameter: the shoulder between them is a face of its own.
     */
    public fun steppedShaft(diameters: List<Double>, lengths: List<Double>, chordTol: Double = DEFAULT_CHORD_TOL): Mesh {
        if (diameters.size < 2 || diameters.size != lengths.size) throw GeometryException("a stepped shaft needs a diameter and a length for two steps or more")
        if ((diameters + lengths).any { !(it > 0.0) }) throw GeometryException("diameters and lengths must be positive")
        if (diameters.zipWithNext().any { (a, b) -> a == b }) throw GeometryException("neighbouring steps must differ in diameter")
        val meridian = ArrayList<Vec2>()
        meridian += Vec2(0.0, 0.0)
        var z = 0.0
        for ((d, length) in diameters.zip(lengths)) {
            meridian += Vec2(d / 2, z)
            z += length
            meridian += Vec2(d / 2, z)
        }
        meridian += Vec2(0.0, z)
        // One polygon for every ring, fine enough for the largest, so that no shoulder can fold over.
        val largest = diameters.maxOf { it } / 2
        return Revolve.revolve(meridian, Profiles.circle(0.0, 0.0, largest, chordTol).map { Vec2(it.x / largest, it.y / largest) })
    }

    /** Plate l x w x t with round through holes and stadium slots. Features must lie strictly inside the plate and not overlap. */
    public fun plate(
        l: Double, w: Double, t: Double,
        holes: List<HoleSpec> = emptyList(), slots: List<SlotSpec> = emptyList(), chordTol: Double = DEFAULT_CHORD_TOL,
    ): Mesh {
        val rings = holes.map { h ->
            if (h.diameter <= 0) throw GeometryException("hole diameter must be positive")
            val r = h.diameter / 2
            if (h.cx - r <= 0 || h.cx + r >= l || h.cy - r <= 0 || h.cy + r >= w) throw GeometryException("hole at (${h.cx}, ${h.cy}) leaves the plate")
            Profiles.circle(h.cx, h.cy, r, chordTol)
        } + slots.map { Profiles.stadium(it.ax, it.ay, it.bx, it.by, it.width, chordTol) }
        return Extrude.extrude(Profile(Profiles.rect(0.0, 0.0, l, w), rings), t)
    }

    /** Standalone slot-shaped bar (stadium outline) of thickness [t]. */
    public fun slot(slot: SlotSpec, t: Double, chordTol: Double = DEFAULT_CHORD_TOL): Mesh =
        Extrude.extrude(Profile(Profiles.stadium(slot.ax, slot.ay, slot.bx, slot.by, slot.width, chordTol)), t)

    /** L-bracket: horizontal leg [a] x [ty] and vertical leg [tx] x [b] in the xy plane, extruded by [width] along z. */
    public fun lBracket(a: Double, b: Double, tx: Double, ty: Double, width: Double): Mesh =
        Extrude.extrude(Profile(Profiles.lShape(a, b, tx, ty)), width)
}
