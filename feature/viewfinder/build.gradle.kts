plugins { id("metrologie.android.compose") }

android { namespace = "io.github.bearyjd.metrologie.feature.viewfinder" }

dependencies {
    implementation(project(":ui:design"))
    implementation(project(":session"))
    implementation(project(":core:model"))
    implementation(project(":perception:api"))
    implementation(project(":perception:markeronly"))
    implementation(project(":perception:fiducial"))
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // CameraX (Apache-2.0, no Google Play services dependency). Preview, plus ImageAnalysis behind a toggle.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.tooling.preview)
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    testImplementation(project(":engine:constraints"))
}
