package io.github.bearyjd.metrologie.calibration

import java.io.File
import kotlin.system.exitProcess

/** Dev tool: `./gradlew :calibration:analyseGaugeRr -Pcsv=readings.csv`. Optional env TOL_MM is the full tolerance width (upper minus lower). */
public object AnalyseGaugeRr {
    @JvmStatic
    public fun main(args: Array<String>) {
        try {
            require(args.size == 1 && args[0].isNotEmpty()) { "usage: -Pcsv=<readings.csv>" }
            val tolerance = System.getenv("TOL_MM")?.let { requireNotNull(it.toDoubleOrNull()) { "TOL_MM is not a number: '$it'" } }
            println(GaugeRrReport.render(GaugeRr.analyse(GaugeRrCsv.parse(File(args[0]).readText()), tolerance)))
        } catch (e: IllegalArgumentException) {
            // A refusal is a result for the person at the terminal: the message, not a stack trace.
            System.err.println("gauge R&R refused: ${e.message}")
            exitProcess(1)
        }
    }
}
