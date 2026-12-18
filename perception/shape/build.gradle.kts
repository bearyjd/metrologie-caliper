plugins { id("metrologie.kmp") }

kotlin {
    sourceSets {
        // core:model gives the project value types (ValueClass, Uncertainty, Confirmation, ValueSource) used by OutlineFromTaps.
        commonMain.dependencies { api(project(":core:model")) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
