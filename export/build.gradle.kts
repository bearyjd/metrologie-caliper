plugins {
    id("metrologie.kmp")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":geometry"))
        }
        commonTest.dependencies {
            implementation(project(":testing:fixtures"))
        }
    }
}
