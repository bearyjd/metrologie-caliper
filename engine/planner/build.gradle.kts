plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(project(":core:model"))
                implementation(project(":core:numerics"))
                api(project(":engine:constraints"))
        }
    }
}
