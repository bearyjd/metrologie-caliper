plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":drivers:api"))
            api(project(":project"))
            api(libs.okio)
            api(libs.kotlinx.coroutines.core)
            implementation(project(":core:numerics"))
            implementation(project(":engine:planner"))
            implementation(project(":engine:constraints"))
            implementation(project(":drivers:decoders"))
            implementation(project(":export"))
            // Pure Kotlin (core:model only, no camera types): the tapped outline (ADR-0018) is turned into export input here, the only module that sees both.
            implementation(project(":perception:shape"))
        }
        commonTest.dependencies {
            implementation(project(":testing:fixtures"))
            implementation("com.squareup.okio:okio-fakefilesystem:${libs.versions.okio.get()}")
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
