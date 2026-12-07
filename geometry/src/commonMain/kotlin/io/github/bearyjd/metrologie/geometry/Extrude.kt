package io.github.bearyjd.metrologie.geometry

/** Linear extrusion of a [Profile] along +z. */
public object Extrude {
    /** Watertight prism between z = [z0] and z = [z0] + [height] with outward (counter-clockwise) triangles. */
    public fun extrude(profile: Profile, height: Double, z0: Double = 0.0): Mesh {
        if (!(height > 0.0)) throw GeometryException("height must be positive")
        val v = profile.vertices
        val n = v.size
        val verts = DoubleArray(6 * n)
        for (i in 0 until n) {
            verts[3 * i] = v[i].x; verts[3 * i + 1] = v[i].y; verts[3 * i + 2] = z0
            verts[3 * (n + i)] = v[i].x; verts[3 * (n + i) + 1] = v[i].y; verts[3 * (n + i) + 2] = z0 + height
        }
        val cap = Triangulator.triangulate(profile)
        val tris = ArrayList<Int>(cap.size * 2 + 6 * n)
        var t = 0
        while (t < cap.size) {
            // top: same winding (normal +z); bottom: reversed
            tris += n + cap[t]; tris += n + cap[t + 1]; tris += n + cap[t + 2]
            tris += cap[t]; tris += cap[t + 2]; tris += cap[t + 1]
            t += 3
        }
        for ((ri, ring) in profile.rings.withIndex()) {
            val s = profile.ringStarts[ri]
            for (k in ring.indices) {
                val i = s + k
                val j = s + (k + 1) % ring.size
                tris += i; tris += j; tris += n + j
                tris += i; tris += n + j; tris += n + i
            }
        }
        return Mesh(verts, tris.toIntArray())
    }
}
