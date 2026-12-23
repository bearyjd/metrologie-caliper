plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":drivers:api"))
            api(project(":project"))
            api(libs.okio)
            api(libs.kotlinx.coroutines.core)
            implementation(project(":core:numerics"))
            implementation(project(":calibration"))
            implementation(project(":engine:planner"))
            implementation(project(":engine:constraints"))
            implementation(project(":drivers:decoders"))
            implementation(project(":export"))
            // Pure Kotlin (core:model only, no camera types): the tapped outline (ADR-0018) is turned into export input here, the only module that sees both.
            implementation(project(":perception:shape"))
        }
        commonTest.dependencies {
            implementation(project(":testing:fixtures"))
            implementation("com.squareup.okio:okio-fakefilesystem:${libs.versions.okio.get()}")
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

// Files for the export check (BACKLOG E6-6): every export of every template, read by scripts/export-check/check.py. Not part of `check`.
tasks.register<JavaExec>("exportCheckFiles") {
    description = "Writes the export of every template to build/export-check for scripts/export-check/check.py"
    val test = kotlin.jvm().compilations["test"]
    dependsOn(test.compileTaskProvider)
    classpath(test.output.allOutputs, test.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.session.exportcheck.ExportCheckFiles")
    args(layout.buildDirectory.dir("export-check").get().asFile.path)
    outputs.dir(layout.buildDirectory.dir("export-check"))
    outputs.upToDateWhen { false }
}

// Offline replay of a raw log (BACKLOG E4-15), see src/jvmTest/resources/replay/README.md. Not part of `check`; its tests are.
tasks.register<JavaExec>("replayLog") {
    description = "Replays raw instrument logs through the decoder, the session and the planner"
    val test = kotlin.jvm().compilations["test"]
    dependsOn(test.compileTaskProvider, "jvmTestProcessResources")
    classpath(test.output.allOutputs, test.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.session.replay.ReplayMainKt")
    workingDir = rootDir
}
