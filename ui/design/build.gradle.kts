plugins { id("metrologie.android.compose") }

android { namespace = "io.github.bearyjd.metrologie.ui.design" }

dependencies {
    val bom = platform(libs.compose.bom)
    api(bom)
    api(project(":core:model")) // ValueClass / ModelStatus / PlanStatus appear in the public API
    api(project(":geometry")) // Mesh appears in the MeshPreview signature
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.tooling.preview)
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
}
