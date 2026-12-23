plugins { id("com.android.application") }

android {
    namespace = "spike.arscale"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { applicationId = "spike.arscale"; minSdk = 31; targetSdk = 36; versionCode = 1; versionName = "0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("com.google.ar:core:1.58.0") // present on Google Maven 2026-12-13 (maven-metadata); proprietary terms apply
}
