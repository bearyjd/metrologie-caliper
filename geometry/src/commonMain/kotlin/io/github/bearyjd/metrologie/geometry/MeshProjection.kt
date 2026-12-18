package io.github.bearyjd.metrologie.geometry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Camera preset or free orbit. Angles in degrees; z is up in the mesh (the print bed), x to the right at yaw 0. */
public data class OrbitCamera(val yawDeg: Double, val pitchDeg: Double) {
    /** Dragging by [dxPx] / [dyPx] turns the model; pitch is clamped so the view never flips over the pole. */
    public fun dragged(dxPx: Double, dyPx: Double, degPerPx: Double = 0.5): OrbitCamera =
        OrbitCamera(((yawDeg + dxPx * degPerPx) % 360.0 + 360.0) % 360.0, (pitchDeg + dyPx * degPerPx).coerceIn(-89.0, 89.0))

    public companion object {
        public val ISO: OrbitCamera = OrbitCamera(-35.0, 30.0)
        public val FRONT: OrbitCamera = OrbitCamera(0.0, 0.0)
        public val BACK: OrbitCamera = OrbitCamera(180.0, 0.0)
        public val SIDE: OrbitCamera = OrbitCamera(90.0, 0.0)
        public val TOP: OrbitCamera = OrbitCamera(0.0, 89.0)
    }
}

/**
 * Screen-space triangles of a [Mesh], orthographic, ordered far to near (painter's algorithm). Coordinates are in
 * millimetres around the mesh centre with +y UP on screen (the drawing code flips it); [fitRadiusMm] is the radius
 * of the bounding sphere, so a scale of `viewHalfSize / fitRadiusMm` fits the model at every orientation.
 * [xy] holds 6 numbers per drawn triangle, [light] one brightness in 0..1 per triangle.
 */
public class ProjectedMesh(public val xy: DoubleArray, public val light: DoubleArray, public val fitRadiusMm: Double) {
    public val count: Int get() = light.size

    /**
     * Writes the triangles as screen-pixel vertices (3 per triangle, x then y, y flipped to point down) into [out], which
     * must hold at least `6 * count` floats, and returns the number of floats written. No allocation: the preview reuses
     * one buffer for every frame.
     */
    public fun toScreen(scale: Float, centreX: Float, centreY: Float, out: FloatArray): Int {
        require(out.size >= 6 * count) { "out too small" }
        for (i in 0 until count) {
            for (k in 0 until 3) {
                out[6 * i + 2 * k] = centreX + xy[6 * i + 2 * k].toFloat() * scale
                out[6 * i + 2 * k + 1] = centreY - xy[6 * i + 2 * k + 1].toFloat() * scale
            }
        }
        return 6 * count
    }

    /**
     * Writes one packed ARGB colour per vertex (3 per triangle, flat shading) into [out] (at least `3 * count` ints):
     * the base colour channels (0..255) scaled by each triangle's brightness, fully opaque.
     */
    public fun shadeArgb(baseR: Int, baseG: Int, baseB: Int, out: IntArray): Int {
        require(out.size >= 3 * count) { "out too small" }
        for (i in 0 until count) {
            val l = light[i].coerceIn(0.0, 1.0)
            val c = (0xFF shl 24) or ((baseR * l + 0.5).toInt() shl 16) or ((baseG * l + 0.5).toInt() shl 8) or (baseB * l + 0.5).toInt()
            out[3 * i] = c; out[3 * i + 1] = c; out[3 * i + 2] = c
        }
        return 3 * count
    }
}

/**
 * Pure software projection used by the 3D preview. Back-face culling uses the triangle winding (counter-clockwise
 * seen from outside, see [Mesh]), which is valid for the closed meshes the case builder makes; an open mesh would show
 * holes. Lighting is one headlight plus ambient, so it is a shape cue, not a rendering of the printed material.
 */
public object MeshProjection {
    public const val AMBIENT: Double = 0.25

    /** Order-preserving packing of a depth (as float) into the high 32 bits and the slot index into the low 32. */
    private fun sortKey(depth: Double, slot: Int): Long {
        val bits = depth.toFloat().toRawBits()
        val ordered = if (bits < 0) bits.inv() else bits xor Int.MIN_VALUE // unsigned order == numeric order
        return (ordered.toLong() shl 32) xor Long.MIN_VALUE xor slot.toLong()
    }

    public fun project(mesh: Mesh, camera: OrbitCamera): ProjectedMesh {
        if (mesh.triangleCount == 0) return ProjectedMesh(DoubleArray(0), DoubleArray(0), 1.0)
        val b = mesh.bounds()
        val cx = (b.min.x + b.max.x) / 2; val cy = (b.min.y + b.max.y) / 2; val cz = (b.min.z + b.max.z) / 2
        val yaw = camera.yawDeg * PI / 180; val pitch = camera.pitchDeg * PI / 180
        val cyw = cos(yaw); val syw = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        val n = mesh.vertexCount
        // View space: rotate about z by yaw, then tilt about x by pitch. Camera looks along -depth (depth grows toward the viewer).
        val sx = DoubleArray(n); val sy = DoubleArray(n); val sd = DoubleArray(n)
        var radius = 0.0
        for (i in 0 until n) {
            val x = mesh.vertices[3 * i] - cx; val y = mesh.vertices[3 * i + 1] - cy; val z = mesh.vertices[3 * i + 2] - cz
            // Yaw 0 looks along +y at the model, so x is to the right and the -y face is the front.
            val rx = x * cyw - y * syw
            val ry = x * syw + y * cyw
            sx[i] = rx
            sy[i] = z * cp + ry * sp
            sd[i] = -ry * cp + z * sp
            radius = max(radius, kotlin.math.sqrt(x * x + y * y + z * z))
        }
        val tris = mesh.triangleCount
        val keep = IntArray(tris); val key = LongArray(tris); val light = DoubleArray(tris)
        var m = 0
        for (t in 0 until tris) {
            val a = mesh.triangles[3 * t]; val bb = mesh.triangles[3 * t + 1]; val c = mesh.triangles[3 * t + 2]
            val ux = sx[bb] - sx[a]; val uy = sy[bb] - sy[a]; val ud = sd[bb] - sd[a]
            val vx = sx[c] - sx[a]; val vy = sy[c] - sy[a]; val vd = sd[c] - sd[a]
            val nx = uy * vd - ud * vy; val ny = ud * vx - ux * vd; val nd = ux * vy - uy * vx
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nd * nd)
            if (len == 0.0 || nd <= 0.0) continue // degenerate, or facing away from the viewer
            keep[m] = t; key[m] = sortKey((sd[a] + sd[bb] + sd[c]) / 3, m); light[m] = AMBIENT + (1 - AMBIENT) * (nd / len); m++
        }
        val sorted = key.copyOf(m); sorted.sort() // far (small depth) first; primitive sort, no boxing
        val xy = DoubleArray(6 * m); val l = DoubleArray(m)
        for (o in 0 until m) {
            val idx = (sorted[o] and 0xffffffffL).toInt()
            val t = keep[idx]
            for (k in 0 until 3) { val v = mesh.triangles[3 * t + k]; xy[6 * o + 2 * k] = sx[v]; xy[6 * o + 2 * k + 1] = sy[v] }
            l[o] = light[idx]
        }
        return ProjectedMesh(xy, l, if (radius > 0.0) radius else 1.0)
    }
}
