package io.github.bearyjd.metrologie.geometry

import kotlin.math.sqrt

/** Raised when input geometry is invalid or a construction cannot be completed. */
public class GeometryException(message: String) : RuntimeException(message)

/** 2D point or vector, millimetres. */
public data class Vec2(val x: Double, val y: Double) {
    public operator fun plus(o: Vec2): Vec2 = Vec2(x + o.x, y + o.y)
    public operator fun minus(o: Vec2): Vec2 = Vec2(x - o.x, y - o.y)
    public operator fun times(s: Double): Vec2 = Vec2(x * s, y * s)
    public infix fun cross(o: Vec2): Double = x * o.y - y * o.x
    public infix fun dot(o: Vec2): Double = x * o.x + y * o.y
    public val length: Double get() = sqrt(x * x + y * y)
}

/** 3D point or vector, millimetres. */
public data class Vec3(val x: Double, val y: Double, val z: Double) {
    public operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    public operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    public operator fun times(s: Double): Vec3 = Vec3(x * s, y * s, z * s)
    public infix fun cross(o: Vec3): Vec3 = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    public infix fun dot(o: Vec3): Double = x * o.x + y * o.y + z * o.z
    public val length: Double get() = sqrt(dot(this))
    public fun normalized(): Vec3 { val l = length; return if (l == 0.0) this else Vec3(x / l, y / l, z / l) }
}

/** Axis-aligned box. */
public data class Bounds3(val min: Vec3, val max: Vec3) {
    public val size: Vec3 get() = max - min
}

/** Signed area of a closed ring (shoelace); positive when counter-clockwise. */
public fun signedArea(ring: List<Vec2>): Double {
    var s = 0.0
    for (i in ring.indices) s += ring[i] cross ring[(i + 1) % ring.size]
    return s / 2.0
}
