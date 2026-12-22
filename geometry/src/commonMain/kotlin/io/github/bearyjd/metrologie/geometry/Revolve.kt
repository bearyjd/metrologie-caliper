package io.github.bearyjd.metrologie.geometry

/** Solid of revolution about the z axis. */
public object Revolve {
    /**
     * [meridian] is a closed outline in (radius, z), counter-clockwise in that half plane, that does not cross itself and touches
     * the axis along one edge at most. Every ring is the same regular polygon of [segments] corners (as in [Profiles.circle]), so a
     * wall inside another never crosses it however thin the material between them is, and the volume is off by the same small factor
     * for every shape. A point of radius 0 is one vertex; an edge along the axis has no surface.
     */
    public fun revolve(meridian: List<Vec2>, segments: Int): Mesh {
        if (meridian.size < 3) throw GeometryException("outline needs at least 3 points")
        if (meridian.any { !(it.x >= 0.0) || !it.y.isFinite() || !it.x.isFinite() }) throw GeometryException("outline leaves the half plane")
        for (i in meridian.indices) if (meridian[i] == meridian[(i + 1) % meridian.size]) throw GeometryException("repeated consecutive point at $i")
        if (!(signedArea(meridian) > 0.0)) throw GeometryException("outline must be counter-clockwise")
        val unit = Profiles.regular(0.0, 0.0, 1.0, segments)
        val verts = ArrayList<Double>()
        val starts = meridian.map { p ->
            val start = verts.size / 3
            if (p.x == 0.0) { verts += 0.0; verts += 0.0; verts += p.y } else for (u in unit) { verts += u.x * p.x; verts += u.y * p.x; verts += p.y }
            start
        }
        fun at(i: Int, k: Int) = starts[i] + if (meridian[i].x == 0.0) 0 else k % segments
        val tris = ArrayList<Int>()
        for (i in meridian.indices) {
            val j = (i + 1) % meridian.size
            for (k in 0 until segments) {
                if (meridian[i].x != 0.0) { tris += at(i, k); tris += at(i, k + 1); tris += at(j, k + 1) }
                if (meridian[j].x != 0.0) { tris += at(i, k); tris += at(j, k + 1); tris += at(j, k) }
            }
        }
        return Mesh(verts.toDoubleArray(), tris.toIntArray())
    }
}
