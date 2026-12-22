plugins { id("metrologie.kmp") }

kotlin {
    sourceSets {
        commonTest.dependencies { }
    }
}

// Dev tools reading a CSV. Exp 20 / VALIDATION P1: ./gradlew :calibration:analyseCaliperCheck -Pcsv=/path/readings.csv
// Gauge R&R (docs/GAUGE_RR.md): ./gradlew :calibration:analyseGaugeRr -Pcsv=/path/readings.csv
fun csvTool(name: String, mainName: String, what: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = what
    val main = kotlin.jvm().compilations.getByName("main")
    classpath = files(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.calibration.$mainName")
    // Relative paths resolve against the directory gradle was started in, not this module's directory.
    val start = gradle.startParameter.currentDir
    val csvArg = providers.gradleProperty("csv").orElse("").get()
    args(if (csvArg.isEmpty() || File(csvArg).isAbsolute) csvArg else File(start, csvArg).path)
}

csvTool("analyseCaliperCheck", "AnalyseCaliperCheck", "Analyses a gauge-block caliper check CSV (bias, sd, fit, U k=2)")
csvTool("analyseGaugeRr", "AnalyseGaugeRr", "Gauge R&R of a parts x sessions x repeats CSV (%GRR, ndc)")
