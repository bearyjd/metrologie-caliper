// BACKLOG E1-2 and E1-5, docs/LICENSING_AND_PRIVACY.md section 8: what the app ships.
// `check` runs the dependency audit of every variant. The APK audit needs built APKs, so it is a task of its own: `apkAudit`.
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import depaudit.ApkAuditTask
import depaudit.DependencyAuditTask
import depaudit.LicencePageTask
import depaudit.ResolvedClasspath

val dependencyAudit = tasks.register("dependencyAudit") {
    group = "verification"
    description = "Checks modules and licences on every runtime classpath; writes an SBOM and THIRD_PARTY_LICENSES per variant."
}
val apkAudit = tasks.register("apkAudit") {
    group = "verification"
    description = "Builds the debug and release APKs of both flavours and checks native library alignment, bundled model weights and the permissions in docs/PRIVACY.md."
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    val sdk = sdkComponents
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }
        val classpath = ResolvedClasspath(variant.runtimeConfiguration, dependencies)
        val audit = tasks.register<DependencyAuditTask>("dependencyAudit$suffix") {
            app = variant.applicationId
            appVersion = variant.outputs.single().versionName
            foss = variant.flavorName == "foss"
            modules = classpath.modules
            direct = classpath.direct
            unidentified = classpath.unidentified
            output = layout.buildDirectory.dir("reports/dependency-audit/${variant.name}")
        }
        dependencyAudit.configure { dependsOn(audit) }

        val page = tasks.register<LicencePageTask>("licencePage$suffix") {
            modules = classpath.modules
            archives.from(classpath.archives.artifactFiles)
            owners = classpath.owners
            notice = rootProject.layout.projectDirectory.file("NOTICE")
            licence = rootProject.layout.projectDirectory.file("LICENSE")
            shared = rootProject.layout.projectDirectory.dir("config/licences")
        }
        checkNotNull(variant.sources.assets).addGeneratedSourceDirectory(page, LicencePageTask::output)

        val apk = tasks.register<ApkAuditTask>("apkAudit$suffix") {
            apks = variant.artifacts.get(SingleArtifact.APK)
            modelsLock = rootProject.layout.projectDirectory.file("config/models.lock")
            privacyDocument = rootProject.layout.projectDirectory.file("docs/PRIVACY.md")
            aapt2 = sdk.aapt2.flatMap { it.executable }
            flavour = variant.flavorName
            applicationId = variant.applicationId
            report = layout.buildDirectory.file("reports/apk-audit/${variant.name}.txt")
        }
        // The profile build type is for timing on a device and is never distributed.
        if (variant.buildType != "profile") apkAudit.configure { dependsOn(apk) }
    }
}
tasks.named("check") { dependsOn(dependencyAudit) }
