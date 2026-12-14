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

    public fun of(data: ByteArray): Long {
        var c = -1
        for (b in data) c = table[(c xor b.toInt()) and 0xff] xor (c ushr 8)
        return (c.inv().toLong()) and 0xffffffffL
    }
}

/** Hand-written ZIP writer using method 0 (stored) only: no compression, no ZIP64, fixed timestamp 1980-01-01 so output is deterministic. */
public object StoredZip {
    public fun write(entries: List<Pair<String, ByteArray>>): ByteArray {
        require(entries.map { it.first }.toSet().size == entries.size) { "duplicate zip entry names" }
        // Sized once: a phone case model is tens of megabytes and doubling buffers would hold it several times.
        val out = ByteSink(22 + entries.sumOf { (name, data) -> data.size + 2 * name.length + 76 })
        val central = ByteSink(1024)
        for ((name, data) in entries) {
            require(name.all { it.code in 0x20..0x7e }) { "zip names are limited to printable ASCII here" }
            val nameBytes = name.encodeToByteArray()
            val crc = Crc32.of(data)
            val offset = out.size.toLong()
            out.u32(0x04034b50); out.u16(20); out.u16(0); out.u16(0); out.u16(0); out.u16(0x21)
            out.u32(crc); out.u32(data.size.toLong()); out.u32(data.size.toLong()); out.u16(nameBytes.size); out.u16(0)
            out.bytes(nameBytes); out.bytes(data)
            central.u32(0x02014b50); central.u16(20); central.u16(20); central.u16(0); central.u16(0); central.u16(0); central.u16(0x21)
            central.u32(crc); central.u32(data.size.toLong()); central.u32(data.size.toLong()); central.u16(nameBytes.size)
            central.u16(0); central.u16(0); central.u16(0); central.u16(0); central.u32(0); central.u32(offset)
            central.bytes(nameBytes)
        }
        val cdOffset = out.size.toLong()
        val cd = central.toByteArray()
        out.bytes(cd)
        out.u32(0x06054b50); out.u16(0); out.u16(0); out.u16(entries.size); out.u16(entries.size)
        out.u32(cd.size.toLong()); out.u32(cdOffset); out.u16(0)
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
        val s = ByteSink(84 + 50 * mesh.triangleCount)
        s.bytes(header); s.u32(mesh.triangleCount.toLong())
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = mesh.triangle(t)
            val n = mesh.normal(t)
            s.f32(n.x.toFloat()); s.f32(n.y.toFloat()); s.f32(n.z.toFloat())
            for (i in intArrayOf(a, b, c)) { val v = mesh.vertex(i); s.f32(v.x.toFloat()); s.f32(v.y.toFloat()); s.f32(v.z.toFloat()) }
            s.u16(0)
        }
        return s.toByteArray()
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

/** 3MF core package (OPC zip). Format facts are from the 3MF core specification as recalled; unverified in Snapmaker Orca (U9). */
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

    /** The model part; [metadata] entries become `<metadata name=...>` (name/value, escaped). */
    public fun modelXml(mesh: Mesh, metadata: List<Pair<String, String>>): String = modelBytes(mesh, metadata).decodeToString()

    private fun modelBytes(mesh: Mesh, metadata: List<Pair<String, String>>): ByteArray {
        // About 45 bytes per vertex and 50 per triangle; written as bytes so that no second copy as text is held.
        val out = ByteSink(1024 + 56 * (mesh.vertexCount + mesh.triangleCount))
        val sb = StringBuilder()
        fun flush() { out.ascii(sb.toString()); sb.clear() }
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<model unit=\"millimeter\" xml:lang=\"en-US\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n")
        for ((k, v) in metadata) sb.append("  <metadata name=\"${Fmt.xmlEscape(k)}\">${Fmt.xmlEscape(Fmt.oneLine(v))}</metadata>\n")
        sb.append("  <resources>\n    <object id=\"1\" type=\"model\">\n      <mesh>\n        <vertices>\n")
        for (i in 0 until mesh.vertexCount) {
            val v = mesh.vertex(i)
            sb.append("          <vertex x=\"${Fmt.num(v.x)}\" y=\"${Fmt.num(v.y)}\" z=\"${Fmt.num(v.z)}\"/>\n")
            flush()
        }
        sb.append("        </vertices>\n        <triangles>\n")
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = mesh.triangle(t)
            sb.append("          <triangle v1=\"$a\" v2=\"$b\" v3=\"$c\"/>\n")
            flush()
        }
        sb.append("        </triangles>\n      </mesh>\n    </object>\n  </resources>\n  <build>\n    <item objectid=\"1\"/>\n  </build>\n</model>\n")
        flush()
        return out.toByteArray()
    }

    /** Complete package bytes: `[Content_Types].xml`, `_rels/.rels`, `3D/3dmodel.model`, stored. */
    public fun package3mf(mesh: Mesh, metadata: List<Pair<String, String>>): ByteArray = StoredZip.write(
        listOf(
            "[Content_Types].xml" to contentTypes().encodeToByteArray(),
            "_rels/.rels" to rels().encodeToByteArray(),
            MODEL_PATH to modelBytes(mesh, metadata),
        ),
    )
}
