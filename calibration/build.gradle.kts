plugins { id("metrologie.kmp") }

kotlin {
    sourceSets {
        commonTest.dependencies { }
    }
}

// Exp 20 / VALIDATION P1 analysis: ./gradlew :calibration:analyseCaliperCheck -Pcsv=/path/readings.csv
tasks.register<JavaExec>("analyseCaliperCheck") {
    group = "verification"
    description = "Analyses a gauge-block caliper check CSV (bias, sd, fit, U k=2)"
    val main = kotlin.jvm().compilations.getByName("main")
    classpath = files(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.calibration.AnalyseCaliperCheck")
    args(providers.gradleProperty("csv").orElse("").get())
}
