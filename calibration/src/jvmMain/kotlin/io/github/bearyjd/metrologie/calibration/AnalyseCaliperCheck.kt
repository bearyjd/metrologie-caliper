package io.github.bearyjd.metrologie.calibration

import java.io.File

/** Dev tool: `./gradlew :calibration:analyseCaliperCheck -Pcsv=readings.csv`. Resolution and reference uncertainty come from env (RES_MM default 0.01, UREF_MM default 0). */
public object AnalyseCaliperCheck {
    @JvmStatic
    public fun main(args: Array<String>) {
        require(args.size == 1 && args[0].isNotEmpty()) { "usage: -Pcsv=<readings.csv>" }
        val res = System.getenv("RES_MM")?.toDouble() ?: 0.01
        val uRef = System.getenv("UREF_MM")?.toDouble() ?: 0.0
        println(CheckReport.render(CaliperCheck.analyse(CheckCsv.parse(File(args[0]).readText()), res, uRef)))
    }
}
