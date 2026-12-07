plugins { id("metrologie.android.library") }

android { namespace = "io.github.bearyjd.metrologie.drivers.android" }

dependencies {
    api(project(":drivers:api"))
    implementation(project(":drivers:decoders"))
    implementation(project(":core:model"))
    implementation(libs.kable.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
}
