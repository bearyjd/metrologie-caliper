plugins { id("metrologie.android.app") }

android {
    namespace = "io.github.bearyjd.metrologie"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "io.github.bearyjd.metrologie"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1-phase0b"
    }
    flavorDimensions += "spatial"
    productFlavors {
        create("foss") { dimension = "spatial"; buildConfigField("String", "FLAVOUR", "\"foss\"") }
        // ARCore provider is added only after Exp 19 and legal review (ADR-0002, ADR-0008).
        create("arcore") { dimension = "spatial"; applicationIdSuffix = ".arcore"; buildConfigField("String", "FLAVOUR", "\"arcore\"") }
    }
    buildTypes {
        // Non-debuggable, debug-signed build for on-device timing only (debug builds run slower); not a release and not distributable.
        create("profile") {
            initWith(getByName("debug"))
            isDebuggable = false
            applicationIdSuffix = ".profile"
            matchingFallbacks += "debug"
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(project(":ui:design"))
    implementation(project(":feature:projects"))
    implementation(project(":feature:instruments"))
    implementation(project(":feature:guided"))
    implementation(project(":feature:export"))
    implementation(project(":feature:viewfinder"))
    implementation(project(":perception:api"))
    implementation(project(":perception:markeronly"))
    implementation(project(":perception:fiducial"))
    implementation(project(":session"))
    implementation(project(":project"))
    implementation(project(":engine:planner"))
    implementation(project(":engine:constraints")) // debug demo mode: ground truth of the simulated plate
    implementation(project(":export"))
    implementation(project(":drivers:android"))
    implementation(project(":drivers:api"))
    implementation(project(":core:model"))
    implementation(libs.okio)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    "arcoreImplementation"(libs.kotlinx.serialization.json) // opt-in online assist only (ADR-0014)
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    "testArcoreImplementation"(libs.kotlinx.serialization.json)
}
