plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(project(":core:model"))
                implementation(libs.kotlinx.coroutines.core)
        }
    }
}
