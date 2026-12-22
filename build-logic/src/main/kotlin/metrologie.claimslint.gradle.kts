// BACKLOG E1-3, MVP AC-21: no prohibited claim (docs/MVP.md section 6.2) in UI strings, export text or README.md.
// Applied to the root project only. Every shipped source set of every module is scanned, not just the UI modules,
// because export and on-screen wording also comes from :export, :session and the engine.
plugins { base }

val claimsLint = tasks.register<claimslint.ClaimsLintTask>("claimsLint") {
    group = "verification"
    description = "Fails on a prohibited claim in UI strings, export text or README.md."
    root = layout.projectDirectory.asFile
    sources.from(
        fileTree(layout.projectDirectory) {
            include("README.md", "**/src/*/**/*.kt", "**/src/*/**/*.java", "**/src/*/res/values*/*.xml")
            exclude("**/build/**", "**/.*/**", "build-logic/**", "spikes/**", "graft/**")
            exclude("**/src/test*/**", "**/src/*Test/**", "**/src/androidTest*/**")
        },
    )
    allowList = layout.projectDirectory.file("config/claims-lint-allow.txt")
    report = layout.buildDirectory.file("reports/claims-lint.txt")
}

// The matcher's own tests live in the included build, which `check` would otherwise not run.
tasks.named("check") { dependsOn(claimsLint, gradle.includedBuild("build-logic").task(":test")) }
