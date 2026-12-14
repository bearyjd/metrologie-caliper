package io.github.bearyjd.metrologie.geometry

/** Solid of revolution about the z axis. */
internal object Revolve {
    /**
     * [meridian] is a closed outline in (radius, z), counter-clockwise in that half plane; [unit] is the counter-clockwise
     * unit circle. Every ring is the same regular polygon, so that one wall inside another cannot cross it however thin the
     * material between them is. A point of radius 0 is one vertex, and an edge along the axis has no surface.
     */
    fun revolve(meridian: List<Vec2>, unit: List<Vec2>): Mesh {
        val n = unit.size
        val coordinates = ArrayList<Double>()
        val rings = meridian.map { point ->
            val start = coordinates.size / 3
            val count = if (point.x == 0.0) 1 else n
            for (k in 0 until count) {
                coordinates += unit[k].x * point.x
                coordinates += unit[k].y * point.x
                coordinates += point.y
            }
            IntArray(n) { start + if (count == 1) 0 else it }
        }
        val triangles = ArrayList<Int>()
        for (i in meridian.indices) {
            val j = (i + 1) % meridian.size
            val a = rings[i]
            val b = rings[j]
            for (k in 0 until n) {
                val next = (k + 1) % n
                if (meridian[i].x != 0.0) { triangles += a[k]; triangles += a[next]; triangles += b[next] }
                if (meridian[j].x != 0.0) { triangles += a[k]; triangles += b[next]; triangles += b[k] }
            }
        }
        return Mesh(coordinates.toDoubleArray(), triangles.toIntArray())
    }
}
