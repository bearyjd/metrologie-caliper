package io.github.bearyjd.metrologie.feature.viewfinder

/** Why the camera stopped after permission was granted. Only a runtime/hardware error exists today. */
enum class CameraFailure { Runtime }

/**
 * Runtime camera state, separate from permission ([CameraPermissionLogic]). Ok -> Failed(reason) -> retry -> Ok.
 * [attempt] increases on every retry; the preview uses it as a key so the old binding and observer are disposed
 * before a new bind. Immutable: callers hold it in Compose state.
 */
data class CameraRuntime(val failure: CameraFailure? = null, val attempt: Int = 0) {
    val failed: Boolean get() = failure != null
    fun fail(reason: CameraFailure = CameraFailure.Runtime): CameraRuntime = copy(failure = reason)
    fun retry(): CameraRuntime = if (failed) CameraRuntime(null, attempt + 1) else this
}
