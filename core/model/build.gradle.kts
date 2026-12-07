plugins {
    id("metrologie.kmp.serialization")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(libs.kotlinx.serialization.json)
                api(libs.kotlinx.datetime)
        }
    }
}
