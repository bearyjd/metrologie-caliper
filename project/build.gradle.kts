plugins {
    id("metrologie.kmp.serialization")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(project(":core:model"))
                implementation(libs.okio)
                api(libs.kotlinx.serialization.json)
        }
    }
}
