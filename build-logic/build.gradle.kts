plugins { `kotlin-dsl` }
dependencies {
    implementation(libs.plugins.kotlin.multiplatform.toPluginDep())
    implementation(libs.plugins.kotlin.serialization.toPluginDep())
    implementation(libs.plugins.kotlin.compose.toPluginDep())
    implementation(libs.plugins.android.application.toPluginDep())
    implementation(libs.plugins.android.library.toPluginDep())
    testImplementation(libs.junit)
}
fun Provider<PluginDependency>.toPluginDep() = map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }
