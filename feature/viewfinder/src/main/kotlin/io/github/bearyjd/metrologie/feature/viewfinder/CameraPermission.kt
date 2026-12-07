package io.github.bearyjd.metrologie.feature.viewfinder

/** What the camera panel should show for the CAMERA runtime permission. */
sealed interface CameraAccess {
    /** Hardware exists and permission is held. */
    data object Granted : CameraAccess

    /** Ask now. [showRationale] is true when the system says an explanation is due (a previous request was denied). */
    data class NeedsRequest(val showRationale: Boolean) : CameraAccess

    /** Denied and the system will no longer show the dialog: only app settings can grant it. */
    data object PermanentlyDenied : CameraAccess

    /** No camera hardware. The rest of the app keeps working. */
    data object NoCamera : CameraAccess
}

/**
 * Pure decision logic for the CAMERA permission (unit tested; the dialogs themselves are UNVERIFIED on device).
 * `shouldShowRationale` is false both before the first request and after "don't ask again", so [askedBefore] (kept by the
 * caller) separates the two cases.
 */
object CameraPermissionLogic {
    fun decide(hasCamera: Boolean, granted: Boolean, askedBefore: Boolean, shouldShowRationale: Boolean): CameraAccess = when {
        !hasCamera -> CameraAccess.NoCamera
        granted -> CameraAccess.Granted
        !askedBefore -> CameraAccess.NeedsRequest(showRationale = false)
        shouldShowRationale -> CameraAccess.NeedsRequest(showRationale = true)
        else -> CameraAccess.PermanentlyDenied
    }
}
