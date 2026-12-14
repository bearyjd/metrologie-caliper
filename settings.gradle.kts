pluginManagement {
    includeBuild("build-logic")
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "metrologie-caliper"

// KMP domain (jvm() target only; ADR-0004)
include(":core:model", ":core:numerics", ":calibration")
include(":engine:constraints", ":engine:planner")
include(":drivers:api", ":drivers:decoders")
include(":project", ":session", ":geometry", ":export")
include(":perception:api", ":perception:markeronly", ":perception:fiducial", ":perception:shape")
include(":testing:fixtures")
// Desktop tools
include(":banc")
project(":banc").projectDir = file("tools/banc")
// Android
include(":drivers:android")
include(":ui:design")
include(":feature:projects", ":feature:instruments", ":feature:guided", ":feature:export", ":feature:viewfinder")
include(":app")
