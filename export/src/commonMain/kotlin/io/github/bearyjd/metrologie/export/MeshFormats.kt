package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.Vec3

/** CRC-32 (IEEE 802.3, as used by ZIP). */
public object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    public fun of(data: ByteArray): Long = of(data, 0, data.size)

    /** CRC-32 of `data[from until to]`, read in place. */
    public fun of(data: ByteArray, from: Int, to: Int): Long {
        require(from in 0..to && to <= data.size) { "range $from..$to of ${data.size} bytes" }
        var c = -1
        for (i in from until to) c = table[(c xor data[i].toInt()) and 0xff] xor (c ushr 8)
        return (c.inv().toLong()) and 0xffffffffL
    }
}

/** Hand-written ZIP writer using method 0 (stored) only: no compression, no ZIP64, fixed timestamp 1980-01-01 so output is deterministic. */
public object StoredZip {
    /**
     * One entry whose bytes are written straight into the zip: [length] is the exact number of bytes [write] appends. The entry's
     * bytes then exist once, inside the zip, and not a second time as an array of their own (the model part of a case 3MF is tens of
     * megabytes; step G1).
     */
    internal class Part(val name: String, val length: Int, val write: (ByteSink) -> Unit)

    public fun write(entries: List<Pair<String, ByteArray>>): ByteArray =
        writeParts(entries.map { (name, data) -> Part(name, data.size) { it.bytes(data) } })

    internal fun writeParts(entries: List<Part>): ByteArray {
        require(entries.map { it.name }.toSet().size == entries.size) { "duplicate zip entry names" }
        // The exact size of the file, so the sink is allocated once and never copied (a case 3MF is tens of megabytes).
        var total = 22L
        for (e in entries) { require(e.length >= 0) { "negative entry length" }; total += 30L + 46L + 2L * e.name.length + e.length }
        require(total <= Int.MAX_VALUE - 16) { "zip too large (no ZIP64 here)" }
        val out = ByteSink(total.toInt())
        val central = ByteSink(1024)
        for (e in entries) {
            val name = e.name
            require(name.all { it.code in 0x20..0x7e }) { "zip names are limited to printable ASCII here" }
            val nameBytes = name.encodeToByteArray()
            val length = e.length.toLong()
            val offset = out.size
            // The CRC stands before the data in the file but is only known after it: 0 is written, then the data, then the field is set.
            out.u32(0x04034b50); out.u16(20); out.u16(0); out.u16(0); out.u16(0); out.u16(0x21)
            out.u32(0); out.u32(length); out.u32(length); out.u16(nameBytes.size); out.u16(0)
            out.bytes(nameBytes)
            val dataStart = out.size
            e.write(out)
            check(out.size - dataStart == e.length) { "zip entry $name: announced ${e.length} bytes, wrote ${out.size - dataStart}" }
            val crc = out.crc32From(dataStart)
            out.patchU32(offset + 14, crc)
            central.u32(0x02014b50); central.u16(20); central.u16(20); central.u16(0); central.u16(0); central.u16(0); central.u16(0x21)
            central.u32(crc); central.u32(length); central.u32(length); central.u16(nameBytes.size)
            central.u16(0); central.u16(0); central.u16(0); central.u16(0); central.u32(0); central.u32(offset.toLong())
            central.bytes(nameBytes)
        }
        val cdOffset = out.size.toLong()
        val cd = central.toByteArray()
        out.bytes(cd)
        out.u32(0x06054b50); out.u16(0); out.u16(0); out.u16(entries.size); out.u16(entries.size)
        out.u32(cd.size.toLong()); out.u32(cdOffset); out.u16(0)
        check(out.exactlyFull) { "zip: counted $total bytes, wrote ${out.size}" }
        return out.toByteArray()
    }
}

/** STL writers. Units are millimetres by convention (STL carries none); say so wherever the file is shared. */
public object Stl {
    /** Binary STL: 80-byte header (text, never starting with "solid"), uint32 count, 50 bytes per triangle. */
    public fun binary(mesh: Mesh, headerText: String = "binary STL, units mm"): ByteArray {
        val header = ByteArray(80) { 0x20 }
        val text = ("bin " + headerText.filter { it.code in 0x20..0x7e }).encodeToByteArray()
        text.copyInto(header, 0, 0, minOf(text.size, 80))
        val n = mesh.triangleCount
        val out = ByteArray(84 + 50 * n)
        header.copyInto(out)
        putU32(out, 80, n)
        val vs = mesh.vertices; val ts = mesh.triangles
        // Written straight into the array from the index arrays (no per-triangle objects: the case mesh has ~700k triangles). Same bytes as the
        // normal/vertex based writer: unit normal in doubles, then each float32 little-endian.
        for (t in 0 until n) putTriangle(out, 84 + 50 * t, vs, ts, t)
        return out
    }

    /** One 50-byte record (a small function so a runtime that compiles by call count reaches compiled code early); the attribute bytes stay 0. */
    private fun putTriangle(out: ByteArray, o: Int, vs: DoubleArray, ts: IntArray, t: Int) {
        val a = 3 * ts[3 * t]; val b = 3 * ts[3 * t + 1]; val c = 3 * ts[3 * t + 2]
        val ux = vs[b] - vs[a]; val uy = vs[b + 1] - vs[a + 1]; val uz = vs[b + 2] - vs[a + 2]
        val wx = vs[c] - vs[a]; val wy = vs[c + 1] - vs[a + 1]; val wz = vs[c + 2] - vs[a + 2]
        var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
        val l = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        if (l != 0.0) { nx /= l; ny /= l; nz /= l }
        putU32(out, o, nx.toFloat().toRawBits()); putU32(out, o + 4, ny.toFloat().toRawBits()); putU32(out, o + 8, nz.toFloat().toRawBits())
        putU32(out, o + 12, vs[a].toFloat().toRawBits()); putU32(out, o + 16, vs[a + 1].toFloat().toRawBits()); putU32(out, o + 20, vs[a + 2].toFloat().toRawBits())
        putU32(out, o + 24, vs[b].toFloat().toRawBits()); putU32(out, o + 28, vs[b + 1].toFloat().toRawBits()); putU32(out, o + 32, vs[b + 2].toFloat().toRawBits())
        putU32(out, o + 36, vs[c].toFloat().toRawBits()); putU32(out, o + 40, vs[c + 1].toFloat().toRawBits()); putU32(out, o + 44, vs[c + 2].toFloat().toRawBits())
    }

    private fun putU32(out: ByteArray, o: Int, v: Int) {
        out[o] = v.toByte(); out[o + 1] = (v ushr 8).toByte(); out[o + 2] = (v ushr 16).toByte(); out[o + 3] = (v ushr 24).toByte()
    }

    /**
     * Reads a binary STL written by [binary] (or any binary STL) into an indexed [Mesh], welding vertices that have
     * identical float coordinates. Returns null if the byte count does not match the triangle count in the header.
     * Used to read the generated file back rather than recompute it.
     */
    public fun parseBinary(bytes: ByteArray): Mesh? {
        if (bytes.size < 84) return null
        fun u32(o: Int): Long = (bytes[o].toLong() and 0xff) or ((bytes[o + 1].toLong() and 0xff) shl 8) or
            ((bytes[o + 2].toLong() and 0xff) shl 16) or ((bytes[o + 3].toLong() and 0xff) shl 24)
        val n = u32(80)
        if (n > Int.MAX_VALUE / 50 || bytes.size.toLong() != 84L + 50L * n) return null
        fun f32(o: Int): Float = Float.fromBits(u32(o).toInt())
        val index = HashMap<Triple<Int, Int, Int>, Int>()
        val verts = ArrayList<Double>(); val tris = IntArray(3 * n.toInt())
        for (t in 0 until n.toInt()) {
            val base = 84 + 50 * t + 12
            for (k in 0 until 3) {
                val o = base + 12 * k
                val x = f32(o); val y = f32(o + 4); val z = f32(o + 8)
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
                val key = Triple(x.toRawBits(), y.toRawBits(), z.toRawBits())
                tris[3 * t + k] = index.getOrPut(key) { verts.add(x.toDouble()); verts.add(y.toDouble()); verts.add(z.toDouble()); verts.size / 3 - 1 }
            }
        }
        return Mesh(verts.toDoubleArray(), tris)
    }

    /**
     * Reads a binary STL into a coarse [Mesh] of roughly [maxTriangles] triangles or fewer, without ever holding the
     * full indexed mesh: vertex clustering on a uniform grid (cell size from the surface area), streaming over [bytes].
     * Each cluster becomes one vertex at the mean of its corners; triangles whose corners fall into fewer than three
     * clusters are dropped; winding is kept. Corners of triangles with an edge longer than two cells (the few long, thin
     * triangles that make up a flat face of a simplified mesh) are not clustered but kept where they are, so flat faces keep
     * their true normals (the count can then exceed [maxTriangles] by a modest factor). The result is a shape cue for the preview, NOT the geometry of the file
     * (volume and thin features are not preserved). Returns null on the same malformed inputs as [parseBinary]; a file
     * already within [maxTriangles] is returned as [parseBinary] would.
     */
    public fun parseBinaryPreview(bytes: ByteArray, maxTriangles: Int = 12_000): Mesh? {
        require(maxTriangles >= 4) { "maxTriangles must be at least 4" }
        if (bytes.size < 84) return null
        fun u32(o: Int): Long = (bytes[o].toLong() and 0xff) or ((bytes[o + 1].toLong() and 0xff) shl 8) or
            ((bytes[o + 2].toLong() and 0xff) shl 16) or ((bytes[o + 3].toLong() and 0xff) shl 24)
        val n = u32(80)
        if (n > Int.MAX_VALUE / 50 || bytes.size.toLong() != 84L + 50L * n) return null
        val count = n.toInt()
        if (count <= maxTriangles) return parseBinary(bytes)
        fun f32(o: Int): Float = Float.fromBits(u32(o).toInt())
        // Pass 1: finite check, bounds and surface area.
        var mnx = Double.MAX_VALUE; var mny = mnx; var mnz = mnx
        var mxx = -Double.MAX_VALUE; var mxy = mxx; var mxz = mxx
        var area = 0.0
        val c = DoubleArray(9)
        for (t in 0 until count) {
            val base = 84 + 50 * t + 12
            for (k in 0 until 9) {
                val v = f32(base + 4 * k)
                if (!v.isFinite()) return null
                c[k] = v.toDouble()
            }
            for (k in 0 until 3) {
                mnx = minOf(mnx, c[3 * k]); mxx = maxOf(mxx, c[3 * k])
                mny = minOf(mny, c[3 * k + 1]); mxy = maxOf(mxy, c[3 * k + 1])
                mnz = minOf(mnz, c[3 * k + 2]); mxz = maxOf(mxz, c[3 * k + 2])
            }
            val ux = c[3] - c[0]; val uy = c[4] - c[1]; val uz = c[5] - c[2]
            val vx = c[6] - c[0]; val vy = c[7] - c[1]; val vz = c[8] - c[2]
            val cx = uy * vz - uz * vy; val cy = uz * vx - ux * vz; val cz = ux * vy - uy * vx
            area += kotlin.math.sqrt(cx * cx + cy * cy + cz * cz) / 2
        }
        val extent = maxOf(mxx - mnx, mxy - mny, mxz - mnz)
        if (extent <= 0.0 || area <= 0.0) return null
        // About two triangles per occupied cell face-on; keep the grid within the 21 bits per axis the key packs.
        val cell = maxOf(kotlin.math.sqrt(2 * area / maxTriangles), extent / 2_000_000.0)
        // Pass 2: corners of long triangles are pinned (kept at their own position). A flat face of a simplified case is a few long, thin
        // triangles; clustering their corners with their neighbours tilts them, and the shading of flat faces turns noisy.
        val longEdge2 = 4 * cell * cell
        val pinned = HashSet<Long>()
        fun posKey(ox: Int): Long {
            var h = u32(ox) * -7046029254386353131L + u32(ox + 4)
            h = h * -7046029254386353131L + u32(ox + 8)
            return h xor (h ushr 29)
        }
        for (t in 0 until count) {
            val base = 84 + 50 * t + 12
            var longest = 0.0
            for (k in 0 until 3) {
                val k2 = (k + 1) % 3
                val dx = (f32(base + 12 * k) - f32(base + 12 * k2)).toDouble(); val dy = (f32(base + 12 * k + 4) - f32(base + 12 * k2 + 4)).toDouble()
                val dz = (f32(base + 12 * k + 8) - f32(base + 12 * k2 + 8)).toDouble()
                longest = maxOf(longest, dx * dx + dy * dy + dz * dz)
            }
            if (longest > longEdge2) for (k in 0 until 3) pinned += posKey(base + 12 * k)
        }
        // Pass 3: cluster the rest. Corners are clustered per face class (+-x, +-y, +-z within 5 degrees of the triangle's normal, or other): a flat
        // face is only averaged with corners of parallel faces facing the same way, so it stays on its plane and walls are not tilted by the floor
        // beside them or by the opposite side of a thin wall. The price is small gaps along edges between classes (at most about a cell).
        val indexByClass = Array(7) { HashMap<Long, Int>() }
        val pinnedId = HashMap<Long, Int>()
        var sum = DoubleArray(3 * 1024); var num = IntArray(1024); var verts = 0
        var tris = IntArray(3 * 1024); var m = 0
        val ids = IntArray(3)
        val px = DoubleArray(3); val py = DoubleArray(3); val pz = DoubleArray(3)
        val cosAxis = kotlin.math.cos(5.0 * kotlin.math.PI / 180)
        for (t in 0 until count) {
            val base = 84 + 50 * t + 12
            for (k in 0 until 3) { px[k] = f32(base + 12 * k).toDouble(); py[k] = f32(base + 12 * k + 4).toDouble(); pz[k] = f32(base + 12 * k + 8).toDouble() }
            val ux = px[1] - px[0]; val uy = py[1] - py[0]; val uz = pz[1] - pz[0]
            val vx = px[2] - px[0]; val vy = py[2] - py[0]; val vz = pz[2] - pz[0]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            val nl = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            var cls = -1
            if (nl > 0.0) {
                if (kotlin.math.abs(nx) >= cosAxis * nl) cls = if (nx > 0) 0 else 1
                else if (kotlin.math.abs(ny) >= cosAxis * nl) cls = if (ny > 0) 2 else 3
                else if (kotlin.math.abs(nz) >= cosAxis * nl) cls = if (nz > 0) 4 else 5
            }
            for (k in 0 until 3) {
                val pk = posKey(base + 12 * k)
                val isPinned = pk in pinned
                val key = if (isPinned) pk else {
                    val ix = ((px[k] - mnx) / cell).toLong(); val iy = ((py[k] - mny) / cell).toLong(); val iz = ((pz[k] - mnz) / cell).toLong()
                    (ix shl 42) or (iy shl 21) or iz
                }
                val table = if (isPinned) pinnedId else indexByClass[if (cls < 0) 6 else cls]
                var id = table[key]
                if (id == null) {
                    id = verts++
                    table[key] = id
                    if (id == num.size) { sum = sum.copyOf(sum.size * 2); num = num.copyOf(num.size * 2) }
                }
                sum[3 * id] += px[k]; sum[3 * id + 1] += py[k]; sum[3 * id + 2] += pz[k]; num[id]++
                ids[k] = id
            }
            if (ids[0] == ids[1] || ids[1] == ids[2] || ids[0] == ids[2]) continue
            if (3 * m + 3 > tris.size) tris = tris.copyOf(tris.size * 2)
            tris[3 * m] = ids[0]; tris[3 * m + 1] = ids[1]; tris[3 * m + 2] = ids[2]; m++
        }
        val out = DoubleArray(3 * verts)
        for (i in 0 until verts) { out[3 * i] = sum[3 * i] / num[i]; out[3 * i + 1] = sum[3 * i + 1] / num[i]; out[3 * i + 2] = sum[3 * i + 2] / num[i] }
        // Clustering pulls the extremes inward by up to a cell; stretch each axis back so the preview has exactly the file's bounding box.
        val lo = DoubleArray(3) { Double.MAX_VALUE }; val hi = DoubleArray(3) { -Double.MAX_VALUE }
        for (i in 0 until verts) for (a in 0 until 3) { lo[a] = minOf(lo[a], out[3 * i + a]); hi[a] = maxOf(hi[a], out[3 * i + a]) }
        val fmn = doubleArrayOf(mnx, mny, mnz); val fmx = doubleArrayOf(mxx, mxy, mxz)
        for (a in 0 until 3) if (hi[a] - lo[a] > 0.0) {
            val sc = (fmx[a] - fmn[a]) / (hi[a] - lo[a])
            for (i in 0 until verts) out[3 * i + a] = fmn[a] + (out[3 * i + a] - lo[a]) * sc
        }
        return Mesh(out, tris.copyOf(3 * m))
    }

    /** ASCII STL. The `solid` name line carries [name] (one line, ASCII). */
    public fun ascii(mesh: Mesh, name: String): String {
        val sb = StringBuilder()
        sb.append("solid ").append(name.filter { it.code in 0x20..0x7e }).append('\n')
        fun v(p: Vec3) = "${Fmt.num(p.x)} ${Fmt.num(p.y)} ${Fmt.num(p.z)}"
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = mesh.triangle(t)
            val n = mesh.normal(t)
            sb.append("  facet normal ${Fmt.num(n.x)} ${Fmt.num(n.y)} ${Fmt.num(n.z)}\n    outer loop\n")
            for (i in intArrayOf(a, b, c)) sb.append("      vertex ${v(mesh.vertex(i))}\n")
            sb.append("    endloop\n  endfacet\n")
        }
        sb.append("endsolid ").append(name.filter { it.code in 0x20..0x7e }).append('\n')
        return sb.toString()
    }
}

/**
 * 3MF core package (OPC zip). Format facts are from the 3MF core specification as recalled; import into a slicer is UNVERIFIED
 * (OQ-9, U9, Exp 12): no file written here has been opened in Snapmaker Orca or any other slicer. The zip is stored, not compressed.
 */
public object ThreeMf {
    public const val MODEL_PATH: String = "3D/3dmodel.model"

    public fun contentTypes(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">\n" +
            "  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n" +
            "  <Default Extension=\"model\" ContentType=\"application/vnd.ms-package.3dmanufacturing-3dmodel+xml\"/>\n" +
            "</Types>\n"

    public fun rels(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">\n" +
            "  <Relationship Target=\"/$MODEL_PATH\" Id=\"rel0\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\"/>\n" +
            "</Relationships>\n"

    private fun head(metadata: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<model unit=\"millimeter\" xml:lang=\"en-US\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n")
        for ((k, v) in metadata) sb.append("  <metadata name=\"${Fmt.xmlEscape(k)}\">${Fmt.xmlEscape(Fmt.oneLine(v))}</metadata>\n")
        sb.append("  <resources>\n    <object id=\"1\" type=\"model\">\n      <mesh>\n        <vertices>\n")
        return sb.toString()
    }

    private const val MIDDLE = "        </vertices>\n        <triangles>\n"
    private const val TAIL = "        </triangles>\n      </mesh>\n    </object>\n  </resources>\n  <build>\n    <item objectid=\"1\"/>\n  </build>\n</model>\n"

    /** The model part; [metadata] entries become `<metadata name=...>` (name/value, escaped). */
    public fun modelXml(mesh: Mesh, metadata: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append(head(metadata))
        for (i in 0 until mesh.vertexCount) {
            val v = mesh.vertex(i)
            sb.append("          <vertex x=\"${Fmt.num(v.x)}\" y=\"${Fmt.num(v.y)}\" z=\"${Fmt.num(v.z)}\"/>\n")
        }
        sb.append(MIDDLE)
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = mesh.triangle(t)
            sb.append("          <triangle v1=\"$a\" v2=\"$b\" v3=\"$c\"/>\n")
        }
        sb.append(TAIL)
        return sb.toString()
    }

    // The fixed text of one vertex line and of one triangle line; the numbers go between the pieces.
    private const val V1 = "          <vertex x=\""
    private const val V2 = "\" y=\""
    private const val V3 = "\" z=\""
    private const val T1 = "          <triangle v1=\""
    private const val T2 = "\" v2=\""
    private const val T3 = "\" v3=\""
    private const val LINE_END = "\"/>\n"

    /**
     * The exact number of bytes of [modelBytes] for a head of [headBytes] bytes, counted from the mesh arrays without writing
     * anything. A guess per vertex and per triangle was short for every mesh with 100,000 or more vertices (six-digit indices), and a
     * short guess makes the sink grow to twice its size while the old array is still alive, then copy once more at the end.
     */
    internal fun modelLength(mesh: Mesh, headBytes: Int): Long {
        val vs = mesh.vertices; val ts = mesh.triangles
        var n = headBytes.toLong() + MIDDLE.length + TAIL.length
        n += (V1.length + V2.length + V3.length + LINE_END.length).toLong() * mesh.vertexCount
        for (i in 0 until 3 * mesh.vertexCount) n += TextLength.num6(vs[i])
        n += (T1.length + T2.length + T3.length + LINE_END.length).toLong() * mesh.triangleCount
        for (i in 0 until 3 * mesh.triangleCount) n += TextLength.digits(ts[i].toLong())
        return n
    }

    /**
     * The bytes of [modelXml] (UTF-8), written straight from the mesh arrays: no text of the whole part and no object per vertex or
     * triangle. The case mesh has hundreds of thousands of triangles, and the part as a String would take several times its size.
     * The array is allocated once at its exact size ([modelLength]) and handed out without a copy, whatever the size of the mesh.
     * Tested to be byte for byte the encoding of [modelXml].
     */
    public fun modelBytes(mesh: Mesh, metadata: List<Pair<String, String>>): ByteArray {
        val head = head(metadata).encodeToByteArray()
        val total = modelLength(mesh, head.size)
        require(total <= Int.MAX_VALUE - 16) { "3MF model part too large ($total bytes)" }
        val out = ByteSink(total.toInt())
        writeModel(out, mesh, head)
        check(out.exactlyFull) { "3MF model part: counted $total bytes, wrote ${out.size}" }
        return out.toByteArray()
    }

    /** Appends the model part to [out]: [head] (the encoded text up to `<vertices>`), then the vertex and triangle lines and the tail. */
    private fun writeModel(out: ByteSink, mesh: Mesh, head: ByteArray) {
        val vs = mesh.vertices; val ts = mesh.triangles
        out.bytes(head)
        val vx = V1.encodeToByteArray(); val y = V2.encodeToByteArray(); val z = V3.encodeToByteArray()
        val end = LINE_END.encodeToByteArray()
        for (i in 0 until mesh.vertexCount) {
            out.bytes(vx); out.num6(vs[3 * i]); out.bytes(y); out.num6(vs[3 * i + 1]); out.bytes(z); out.num6(vs[3 * i + 2]); out.bytes(end)
        }
        out.ascii(MIDDLE)
        val t1 = T1.encodeToByteArray(); val t2 = T2.encodeToByteArray(); val t3 = T3.encodeToByteArray()
        for (t in 0 until mesh.triangleCount) {
            out.bytes(t1); out.digits(ts[3 * t].toLong()); out.bytes(t2); out.digits(ts[3 * t + 1].toLong()); out.bytes(t3); out.digits(ts[3 * t + 2].toLong()); out.bytes(end)
        }
        out.ascii(TAIL)
    }

    /**
     * Complete package bytes: `[Content_Types].xml`, `_rels/.rels`, `3D/3dmodel.model`, stored. The model part is written straight
     * into the package ([StoredZip.Part]) and never exists as an array of its own, so the package costs its own size in memory and
     * not twice that. The bytes are those of the three parts handed to [StoredZip.write] (tested).
     */
    public fun package3mf(mesh: Mesh, metadata: List<Pair<String, String>>): ByteArray {
        val head = head(metadata).encodeToByteArray()
        val modelLength = modelLength(mesh, head.size)
        require(modelLength <= Int.MAX_VALUE - 1024) { "3MF model part too large ($modelLength bytes)" }
        val types = contentTypes().encodeToByteArray(); val rels = rels().encodeToByteArray()
        return StoredZip.writeParts(
            listOf(
                StoredZip.Part("[Content_Types].xml", types.size) { it.bytes(types) },
                StoredZip.Part("_rels/.rels", rels.size) { it.bytes(rels) },
                StoredZip.Part(MODEL_PATH, modelLength.toInt()) { writeModel(it, mesh, head) },
            ),
        )
    }
}
