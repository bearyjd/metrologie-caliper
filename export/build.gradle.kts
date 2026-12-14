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
    val caseData = rootProject.file("tools/atelier/tests/data/case")
    inputs.dir(caseData)
    systemProperty("atelier.case.data", caseData.absolutePath)
}
