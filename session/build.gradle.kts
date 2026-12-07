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
        }
        commonTest.dependencies {
            implementation(project(":testing:fixtures"))
            implementation("com.squareup.okio:okio-fakefilesystem:${libs.versions.okio.get()}")
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
