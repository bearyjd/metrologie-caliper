package io.github.bearyjd.metrologie.cli

import kotlin.system.exitProcess

public fun main(args: Array<String>) {
    exitProcess(run(args.toList(), System.out, System.err))
}
