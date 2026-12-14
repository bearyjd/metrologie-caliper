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

tasks.named<Test>("jvmTest") {
    val data = rootProject.file("tools/atelier/tests/data")
    inputs.dir(data)
    systemProperty("atelier.data", data.absolutePath)
    systemProperty("atelier.case.data", data.resolve("case").absolutePath)
}
