// Pure Kotlin Multiplatform domain module, jvm() target only (ADR-0004, SYNTHESIS A5).
plugins { id("org.jetbrains.kotlin.multiplatform") }

kotlin {
    jvmToolchain(17)
    jvm()
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// Architecture rule 2: no android.*, java.*, javax.* in commonMain.
val checkNoPlatformImports = tasks.register("checkNoPlatformImports") {
    val dirs = layout.projectDirectory.dir("src/commonMain")
    inputs.files(fileTree(dirs))   // a tree, not a dir: a JVM-only module has no commonMain
    doLast {
        val bad = Regex("""^\s*import\s+(android|java|javax)\.""")
        val hits = fileTree(dirs) { include("**/*.kt") }.files.flatMap { f ->
            f.readLines().withIndex().filter { bad.containsMatchIn(it.value) }.map { "${f.relativeTo(projectDir)}:${it.index + 1}: ${it.value.trim()}" }
        }
        if (hits.isNotEmpty()) throw GradleException("Platform imports in commonMain (architecture rule 2):\n" + hits.joinToString("\n"))
    }
}
tasks.matching { it.name == "check" }.configureEach { dependsOn(checkNoPlatformImports) }
