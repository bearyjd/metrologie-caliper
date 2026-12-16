plugins { id("metrologie.android.compose") }

android { namespace = "io.github.bearyjd.metrologie.feature.projects" }

dependencies {
    implementation(project(":ui:design"))
    implementation(project(":session"))
    implementation(project(":core:model"))
    implementation(project(":export")) // CaseSketch, the sketch the wizard sends to the session
    implementation(project(":perception:shape"))
    implementation(project(":perception:fiducial"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json) // parses a pasted answer; no network
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}
