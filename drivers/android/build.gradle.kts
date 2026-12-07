plugins { id("metrologie.android.library") }

android { namespace = "io.github.bearyjd.metrologie.drivers.android" }

dependencies {
    api(project(":drivers:api"))
    api(project(":drivers:decoders")) // KeyInput appears in HidKeySink's public API
    api(project(":core:model"))
    implementation(libs.kable.core)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}
