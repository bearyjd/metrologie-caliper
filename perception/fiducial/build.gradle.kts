plugins { id("metrologie.kmp") }

kotlin {
    sourceSets {
        commonMain.dependencies { api(project(":perception:markeronly")) }
        commonTest.dependencies { implementation(libs.kotlinx.coroutines.test) }
    }
}
