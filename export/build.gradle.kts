plugins {
    id("metrologie.kmp.serialization")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(project(":core:model"))
                implementation(project(":core:numerics"))
                implementation(project(":engine:constraints"))
                implementation(project(":geometry"))
                api(libs.kotlinx.serialization.json)
        }
    }
}
