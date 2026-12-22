plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(project(":core:model"))
                implementation(project(":core:numerics"))
        }
    }
}

// Input of the oracle comparison (BACKLOG E4-1, E4-13), read by oracles/check.py. Not part of `check`.
tasks.register<JavaExec>("oracleFiles") {
    description = "Writes matrices, templates and the engine's results to build/oracle for oracles/check.py"
    val test = kotlin.jvm().compilations["test"]
    dependsOn(test.compileTaskProvider)
    classpath(test.output.allOutputs, test.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.engine.constraints.oracle.OracleFiles")
    args(layout.buildDirectory.dir("oracle").get().asFile.path)
    outputs.dir(layout.buildDirectory.dir("oracle"))
    outputs.upToDateWhen { false }
}
