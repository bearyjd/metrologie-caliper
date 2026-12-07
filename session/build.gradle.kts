plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
                api(project(":core:model"))
                implementation(project(":core:numerics"))
                implementation(project(":engine:planner"))
                implementation(project(":engine:constraints"))
                implementation(project(":drivers:api"))
                implementation(project(":project"))
                implementation(libs.kotlinx.coroutines.core)
        }
    }
}
