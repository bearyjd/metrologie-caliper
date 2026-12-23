// The standalone `metrologie` command (BACKLOG E3-7). JVM only; not part of the Android app.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin { jvmToolchain(17) }

application {
    applicationName = "metrologie"
    mainClass.set("io.github.bearyjd.metrologie.cli.MainKt")
}

dependencies {
    implementation(project(":project"))
    testImplementation(kotlin("test"))
    testImplementation(project(":testing:fixtures"))
    testImplementation(libs.kotlinx.coroutines.test)
}
