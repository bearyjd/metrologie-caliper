plugins { id("metrologie.kmp.serialization") }

kotlin {
    sourceSets {
        jvmMain.dependencies {
            implementation(project(":core:model"))
            implementation(project(":drivers:api"))
            implementation(project(":drivers:decoders"))
            implementation(project(":project"))
            implementation(project(":session"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.okio)
        }
    }
}

tasks.named<Test>("jvmTest") {
    inputs.dir("fixtures")
    systemProperty("banc.fixtures", file("fixtures").absolutePath)
}

val main = kotlin.jvm().compilations.getByName("main")

fun JavaExec.banc() {
    classpath = files(main.output.allOutputs, main.runtimeDependencyFiles)
    mainClass.set("io.github.bearyjd.metrologie.banc.MainKt")
    // Relative paths resolve against the repository root, not this module's directory.
    workingDir = rootProject.projectDir
}

// ./gradlew :banc:run --args="--job <job.json> --trace <trace.jsonl> --out <dir>"
tasks.register<JavaExec>("run") {
    group = "application"
    description = "Replays a keystroke trace through a project session and writes the export bundle"
    banc()
}

// A Delete task does not follow symbolic links out of the build directory.
val cleanBundles = tasks.register<Delete>("cleanBundles") { delete(layout.buildDirectory.dir("bundles")) }

tasks.register<JavaExec>("fixtures") {
    group = "verification"
    description = "Replays every fixture into build/bundles/<name>/"
    banc()
    dependsOn(cleanBundles)
    args("--fixtures", file("fixtures").absolutePath, "--out", layout.buildDirectory.dir("bundles").get().asFile.absolutePath)
}
