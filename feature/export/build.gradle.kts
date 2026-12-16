plugins { id("metrologie.android.compose") }

android { namespace = "io.github.bearyjd.metrologie.feature.export" }

dependencies {
    implementation(project(":ui:design"))
    implementation(project(":session"))
    implementation(project(":core:model"))
    implementation(project(":geometry"))
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
