plugins { id("metrologie.android.compose") }

android { namespace = "io.github.bearyjd.metrologie.feature.guided" }

dependencies {
    implementation(project(":ui:design"))
    implementation(project(":session"))
    implementation(project(":core:model"))
    implementation(project(":export")) // CaseSketch, part of the session state
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.tooling.preview)
    testImplementation(libs.junit)
    testImplementation(project(":engine:constraints"))
    testImplementation(kotlin("test"))
    testImplementation(project(":drivers:api")) // the clock of a real session
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("com.squareup.okio:okio-fakefilesystem:${libs.versions.okio.get()}")
}
