package io.github.bearyjd.metrologie.session.replay

import io.github.bearyjd.metrologie.core.model.RawFrameRef
import java.io.File
import kotlin.system.exitProcess
import kotlinx.coroutines.test.runTest

private const val USAGE = "usage: --template <id> [--nx n] [--ny n] [--steps n] [--confirm|--retake|--leave session#seq]... <log.jsonl>..."

private fun refOf(text: String) = RawFrameRef(
    text.substringBeforeLast('#'),
    requireNotNull(text.substringAfterLast('#', "").toLongOrNull()) { "not session#seq: $text" },
)

private fun report(o: ReplayOutcome) = buildString {
    if (o.synthetic) appendLine("SYNTHETIC log: not recorded from an instrument.")
    appendLine("All uncertainties below are PLACEHOLDER unless a reading says otherwise; no accuracy is claimed.")
    appendLine("frames sha256: ${o.framesSha256}")
    appendLine("status: ${o.status}")
    for (p in o.parameters) appendLine("parameter ${p.name} = ${p.valueMm} mm (sigma ${p.sigmaMm}, ${p.valueClass}, determined=${p.determined})")
    for (r in o.readings) appendLine(
        "reading ${r.frames.joinToString { "${it.session}#${it.seq}" }} ${r.value} mm raw '${r.rawText}' ${r.technique} ${r.confirmation} sigma ${r.sigmaMm}" +
            if (r.placeholder) " PLACEHOLDER" else "",
    )
    for (p in o.problems) appendLine("PROBLEM: $p")
}

/** Gradle task `:session:replayLog` (BACKLOG E4-15). */
fun main(args: Array<String>) {
    val files = ArrayList<String>()
    val discrete = HashMap<String, Int>()
    val decisions = HashMap<RawFrameRef, ReplayDecision>()
    var template: String? = null
    var code = 0
    try {
        val rest = args.iterator()
        fun value(flag: String): String { require(rest.hasNext()) { "$flag needs a value" }; return rest.next() }
        while (rest.hasNext()) {
            when (val a = rest.next()) {
                "--template" -> template = value(a)
                "--nx", "--ny", "--steps" -> discrete[a.removePrefix("--")] = value(a).toInt()
                "--confirm" -> decisions[refOf(value(a))] = ReplayDecision.CONFIRM
                "--retake" -> decisions[refOf(value(a))] = ReplayDecision.RETAKE
                "--leave" -> decisions[refOf(value(a))] = ReplayDecision.LEAVE
                else -> { require(!a.startsWith("--")) { "unknown option $a" }; files += a }
            }
        }
        val spec = ReplaySpec(requireNotNull(template) { "--template is required" }, discrete, decisions)
        require(files.isNotEmpty()) { "no log file" }
        val log = files.joinToString("\n") { File(it).readText() }
        runTest {
            val outcome = replayLog(log, spec)
            print(report(outcome))
            if (outcome.problems.isNotEmpty()) code = 1
        }
    } catch (e: Exception) {
        System.err.println("replay refused: ${e.message}\n$USAGE")
        code = 2
    }
    exitProcess(code)
}
