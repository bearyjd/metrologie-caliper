plugins { id("metrologie.kmp") }

kotlin {
    sourceSets {
        commonMain.dependencies { api(project(":perception:api")) }
        commonTest.dependencies { implementation(libs.kotlinx.coroutines.test) }
    }
}
