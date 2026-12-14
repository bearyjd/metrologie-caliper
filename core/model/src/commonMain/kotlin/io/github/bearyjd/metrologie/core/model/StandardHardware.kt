package io.github.bearyjd.metrologie.core.model

import kotlin.math.abs

/*
 * Standard sizes copied from gumyr/bd_warehouse (https://github.com/gumyr/bd_warehouse), Copyright 2024 Gumyr (fasteners),
 * Copyright 2022 Gumyr (bearings), Apache License 2.0 (LICENSES/Apache-2.0.txt, see NOTICE). Commit and files are in
 * [StandardHardware]. Changed from the source: rows and columns were selected (M1.6 to M12 for holes; size, d and D for
 * bearings) and are held as text here. No value was altered. Which standard the upstream values follow is not stated in
 * those files and was not checked (docs/sources/bd_warehouse-2026-12-14.md).
 */

/** What a standard size is. */
public enum class HardwareKind { CLEARANCE_HOLE, TAP_HOLE, BEARING_OUTER, BEARING_BORE }

/** Where one value was read. */
public data class HardwareSource(val repository: String, val commit: String, val file: String, val licence: String)

/** One value of the table. [id] is stable and is what a project records; [label] is for people. */
public data class HardwareSize(val id: String, val kind: HardwareKind, val label: String, val nominal: Quantity, val source: HardwareSource) {
    val nominalMm: Double get() = nominal.magnitude.asDouble
}

/** "This looks like": a table size near a reading. It changes nothing until a person accepts it. */
public data class Proposal(
    val id: String,
    val kind: HardwareKind,
    val label: String,
    val nominal: Quantity,
    val source: HardwareSource,
    val readingMm: Double,
    /** Reading minus nominal. */
    val differenceMm: Double,
)

public object StandardHardware {
    /** A size is offered when the reading is closer to it than this many standard uncertainties (FEATURE_RECOGNITION 5.5). */
    public const val WINDOW_SIGMAS: Double = 2.0

    private fun source(file: String) = HardwareSource(
        "https://github.com/gumyr/bd_warehouse", "bd0ad3c0de32b0e192a1dc5974ab17675be2bb21", "src/bd_warehouse/data/$file", "Apache-2.0",
    )

    /** `Size,Close,Normal,Loose` */
    private val CLEARANCE = """
        M1.6,1.7,1.8,2
        M1.8,2,2.1,2.2
        M2,2.2,2.4,2.6
        M2.5,2.7,2.9,3.1
        M3,3.2,3.4,3.6
        M3.5,3.7,3.9,4.2
        M4,4.3,4.5,4.8
        M5,5.3,5.5,5.8
        M6,6.4,6.6,7
        M7,7.4,7.6,8
        M8,8.4,9,10
        M9,9.45,10,11
        M10,10.5,11,12
        M12,13,14,15
    """

    /** `Size,Soft,Hard`: the drill for tapping into a soft or a hard material. */
    private val TAP = """
        M1.6-0.35,1.25,1.35
        M1.8-0.35,1.45,1.55
        M2-0.45,1.55,1.7
        M2-0.4,1.6,1.75
        M2.2-0.45,1.75,1.9
        M2.5-0.45,2.05,2.2
        M3-0.6,2.4,2.6
        M3-0.5,2.5,2.7
        M3.5-0.6,2.9,3.1
        M4-0.75,3.25,3.5
        M4-0.7,3.3,3.5
        M4.5-0.75,3.75,4
        M5-1,4,4.4
        M5-0.9,4.1,4.4
        M5-0.8,4.2,4.5
        M5.5-0.9,4.6,4.9
        M6-1,5,5.4
        M6-0.75,5.25,5.5
        M7-1.0,6,6.4
        M7-0.75,6.25,6.5
        M8-1.25,6.8,7.2
        M8-1,7,7.4
        M9-1.25,7.8,8.2
        M9-1,8,8.4
        M10-1.5,8.5,9
        M10-1.25,8.8,9.2
        M10-1,9,9.4
        M11-1.5,9.5,10
        M12-1.75,10.3,10.9
        M12-1.5,10.5,11
        M12-1.25,10.8,11.2
    """

    /** `Size,SKT:d,SKT:D`: single row deep groove ball bearings; the size is d-D-width. */
    private val BEARINGS = """
        M3-10-4,3,10
        M4-9-2.5,4,9
        M4-11-4,4,11
        M4-12-4,4,12
        M4-13-5,4,13
        M4-16-5,4,16
        M5-11-3,5,11
        M5-13-4,5,13
        M5-16-5,5,16
        M5-19-6,5,19
        M6-13-3.5,6,13
        M6-15-5,6,15
        M6-19-6,6,19
        M7-14-3.5,7,14
        M7-17-5,7,17
        M7-19-6,7,19
        M7-22-7,7,22
        M8-16-4,8,16
        M8-19-6,8,19
        M8-22-7,8,22
        M8-24-8,8,24
        M9-17-4,9,17
        M9-20-6,9,20
        M9-24-7,9,24
        M9-26-8,9,26
        M10-19-5,10,19
        M10-22-6,10,22
        M10-26-8,10,26
        M10-28-8,10,28
        M10-30-9,10,30
        M10-35-11,10,35
    """

    private fun rows(table: String): List<List<String>> = table.trim().lines().map { it.trim().split(",") }

    public val sizes: List<HardwareSize> = buildList {
        fun add(id: String, kind: HardwareKind, label: String, mm: String, source: HardwareSource) =
            add(HardwareSize(id, kind, label, Quantity.mm(mm), source))
        val clearance = source("clearance_hole_sizes.csv")
        for ((size, close, normal, loose) in rows(CLEARANCE))
            for ((fit, mm) in listOf("close" to close, "normal" to normal, "loose" to loose))
                add("clearance:$size:$fit", HardwareKind.CLEARANCE_HOLE, "$size clearance hole, $fit", mm, clearance)
        val tap = source("tap_hole_sizes.csv")
        for ((size, soft, hard) in rows(TAP))
            for ((material, mm) in listOf("soft" to soft, "hard" to hard))
                add("tap:$size:$material", HardwareKind.TAP_HOLE, "$size tapping hole, $material material", mm, tap)
        val bearing = source("single_row_deep_groove_ball_bearing_parameters.csv")
        for ((size, bore, outer) in rows(BEARINGS)) {
            val name = "ball bearing " + size.removePrefix("M").replace("-", " x ") + " (d x D x B)"
            add("bearing:$size:D", HardwareKind.BEARING_OUTER, "$name, outside diameter D", outer, bearing)
            add("bearing:$size:d", HardwareKind.BEARING_BORE, "$name, bore d", bore, bearing)
        }
    }

    private val byId = sizes.associateBy { it.id }

    public fun byId(id: String): HardwareSize? = byId[id]

    /**
     * The sizes that a diameter reading of [readingMm] with standard uncertainty [sigmaMm] looks like, nearest first. Inside
     * jaws read a hole (clearance hole, tapping hole, bearing seat), outside jaws a shaft (bearing bore); other jaws and
     * numbers that are not usable give nothing. A proposal is a resemblance, not an identification.
     */
    public fun propose(readingMm: Double, sigmaMm: Double, jaw: ContactMode): List<Proposal> {
        if (!readingMm.isFinite() || readingMm <= 0.0 || !sigmaMm.isFinite() || sigmaMm <= 0.0) return emptyList()
        if (jaw != ContactMode.INSIDE && jaw != ContactMode.OUTSIDE) return emptyList()
        return sizes.filter { (it.kind == HardwareKind.BEARING_BORE) == (jaw == ContactMode.OUTSIDE) }
            .filter { abs(readingMm - it.nominalMm) < WINDOW_SIGMAS * sigmaMm }
            .sortedBy { abs(readingMm - it.nominalMm) }
            .map { Proposal(it.id, it.kind, it.label, it.nominal, it.source, readingMm, readingMm - it.nominalMm) }
    }
}
