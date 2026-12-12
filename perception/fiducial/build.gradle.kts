plugins { id("metrologie.kmp") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":perception:markeronly"))
            api(project(":core:model"))
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
            implementation(project(":perception:shape"))
        }
    }
}

// Printable boards: a declared-output task so the files are recreated whenever they are missing or the generator changes
// (a jvmTest side effect is not a Gradle output and is skipped when tests are up to date). Print at 100% and verify the scale bar.
tasks.register<JavaExec>("writeBoardSvgs") {
    group = "documentation"
    description = "Writes the PLACEHOLDER fiducial board SVGs (A4, Letter) to build/boards"
    val main = kotlin.jvm().compilations.getByName("main")
    classpath = files(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.perception.fiducial.WriteBoardSvgs")
    val out = layout.buildDirectory.dir("boards")
    args(out.get().asFile.absolutePath)
    outputs.dir(out)
}
