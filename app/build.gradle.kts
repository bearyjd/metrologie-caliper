plugins {
    id("metrologie.android.app")
    id("metrologie.depaudit")
}

android {
    namespace = "io.github.bearyjd.metrologie"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.ventouxlabs.metrologie" // fixed at the first release (OQ-24); the Kotlin packages keep their old name
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    flavorDimensions += "spatial"
    productFlavors {
        create("foss") { dimension = "spatial"; buildConfigField("String", "FLAVOUR", "\"foss\"") }
        // ARCore provider is added only after Exp 19 and legal review (ADR-0002, ADR-0008).
        create("arcore") { dimension = "spatial"; applicationIdSuffix = ".arcore"; buildConfigField("String", "FLAVOUR", "\"arcore\"") }
    }
    // Optional release signing, read ONLY from the environment (never from the repo). Skipped when absent, so the
    // build works for everyone and in CI and the release APK stays unsigned. The owner decides the real key (not done here).
    val releaseKeystore = System.getenv("METROLOGIE_RELEASE_KEYSTORE")
    val releaseStorePass = System.getenv("METROLOGIE_RELEASE_STORE_PASSWORD")
    val releaseKeyAlias = System.getenv("METROLOGIE_RELEASE_KEY_ALIAS")
    val releaseKeyPass = System.getenv("METROLOGIE_RELEASE_KEY_PASSWORD")
    val signRelease = !releaseKeystore.isNullOrBlank() && !releaseStorePass.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() && !releaseKeyPass.isNullOrBlank() && file(releaseKeystore).isFile
    if (signRelease) {
        signingConfigs.create("release") {
            storeFile = file(releaseKeystore!!)
            storePassword = releaseStorePass
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPass
        }
    }
    // Reproducible release (BACKLOG E7-1; checked by scripts/reproducible-release). AGP otherwise adds a dependency list, encrypted
    // for Google Play, to the signing block of a signed APK: nobody else can read it or rebuild it. It does not touch an unsigned APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    buildTypes {
        // Minified (R8) and resource-shrunk release. Unsigned unless the four METROLOGIE_RELEASE_* variables are set.
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // META-INF/version-control-info.textproto depends on the checkout, not on the sources: it holds the commit in a normal
            // clone and an error text in a git worktree (seen) or outside git. A release is identified by its tag and hash instead.
            vcsInfo { include = false }
            if (signRelease) signingConfig = signingConfigs.getByName("release")
        }
        // An app of its own: a debug build cannot replace the signed release, and uninstalling that one would delete its projects.
        getByName("debug") { applicationIdSuffix = ".debug" }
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
    // H1: not used directly. Raises the version Compose UI and Activity bring in (1.1.2), which crashed on a back swipe with a
    // menu open. Version alignment moves navigationevent-compose to the same version. Remove once the Compose BOM itself brings
    // 1.2.0 or later. See BackGestureAfterPopupClosedTest.
    constraints { implementation(libs.androidx.navigationevent) { because("H1: 1.1.2 throws when a back gesture reports to a closed popup") } }
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    "arcoreImplementation"(libs.kotlinx.serialization.json) // opt-in online assist only (ADR-0014)
    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    "testArcoreImplementation"(libs.kotlinx.serialization.json)
}

// UserDocsTest reads the user documents, so a change to them alone must re-run the unit tests.
tasks.withType<Test>().configureEach {
    inputs.files(rootProject.files("README.md", "docs/FIRST_DAY.md", "docs/INSTRUMENT_SUPPORT.md", "docs/CLAIMS.md"), rootProject.fileTree("docs/releases"))
        .withPropertyName("userDocs").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(rootProject.files("docs/VALUE_TEST.md", "docs/MVP.md")).withPropertyName("valueTestDocs").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.file("docs/value-test")).withPropertyName("valueTestSheets").withPathSensitivity(PathSensitivity.RELATIVE)
    val labelSources = listOf("app", "feature/export", "feature/guided", "feature/instruments", "feature/projects", "feature/viewfinder", "ui/design")
        .map { "$it/src/main/res/values/strings.xml" }
    inputs.files(rootProject.files(labelSources)).withPropertyName("userDocLabels").withPathSensitivity(PathSensitivity.RELATIVE)
}
