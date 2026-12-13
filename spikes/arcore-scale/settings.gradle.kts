// THROWAWAY SPIKE (Exp "phone scale", docs/PHONE_CASE_PLAN.md section 2). Standalone on purpose: the proprietary ARCore AAR
// must not enter the main build (ADR-0002/0008). Nothing here is product code or a result.
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "arcore-scale-spike"
include(":app")
