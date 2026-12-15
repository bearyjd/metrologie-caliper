package io.github.bearyjd.metrologie.banc

import java.io.File
import kotlin.system.exitProcess

private const val USAGE =
    "usage: --job <job.json> --trace <trace.jsonl> --out <dir> [--report <dir>]  |  --fixtures <dir> --out <dir>"

/** `--job`/`--trace` replays one run, and `--report` writes its deviation report; `--fixtures` replays every `<name>.job.json` of a directory into `<out>/<name>/`. */
fun main(args: Array<String>) {
    val options = args.toList().chunked(2).associate { it.first() to it.getOrNull(1) }
    try {
        fun option(name: String) = File(options[name] ?: fail(USAGE))
        when (options.keys) {
            setOf("--job", "--trace", "--out") -> run(option("--job"), option("--trace"), option("--out"))
            setOf("--job", "--trace", "--out", "--report") -> run(option("--job"), option("--trace"), option("--out"), option("--report"))
            setOf("--fixtures", "--out") -> {
                val jobs = option("--fixtures").listFiles { f -> f.name.endsWith(".job.json") }.orEmpty().sorted()
                if (jobs.isEmpty()) fail("no *.job.json in ${option("--fixtures").path}")
                val root = option("--out").absoluteFile
                refuseSymlink(root)
                for (job in jobs) {
                    val name = job.name.removeSuffix(".job.json")
                    requireSafeName(name, "fixture ${job.path}")
                    run(job, job.resolveSibling("$name.trace.jsonl"), File(root, name))
                }
            }
            else -> fail(USAGE)
        }
    } catch (e: ReplayFailure) {
        System.err.println("banc: ${e.message}")
        exitProcess(1)
    }
}

private fun run(job: File, trace: File, out: File, report: File? = null) {
    replay(job, trace, out, report)
    println("banc: ${job.name} -> ${out.path}" + report?.let { ", report ${it.path}" }.orEmpty())
}
