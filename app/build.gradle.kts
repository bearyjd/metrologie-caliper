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
        create("foss") { dimension = "spatial" }
        // ARCore provider is added only after Exp 19 and legal review (ADR-0002, ADR-0008).
        create("arcore") { dimension = "spatial"; applicationIdSuffix = ".arcore" }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(project(":ui:design"))
    implementation(project(":feature:projects"))
    implementation(project(":feature:instruments"))
    implementation(project(":feature:guided"))
    implementation(project(":feature:export"))
    implementation(project(":session"))
    implementation(project(":project"))
    implementation(project(":engine:planner"))
    implementation(project(":export"))
    implementation(project(":drivers:android"))
    implementation(project(":core:model"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.core.ktx)
}
