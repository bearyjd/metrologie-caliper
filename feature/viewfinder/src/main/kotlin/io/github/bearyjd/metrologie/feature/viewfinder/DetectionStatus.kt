package io.github.bearyjd.metrologie.feature.viewfinder

import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.RegistrationState

enum class DetectionStatusKind {
    /** Detection switched off: nothing is analysed. */
    OFF,

    /** On, but the analyser has delivered no frame for longer than the stall threshold (or never). */
    STALLED,

    /** On and frames are arriving. */
    RUNNING,
}

/**
 * What the compact line under the camera preview says. Text-free so the decision is testable; the screen maps it to strings.
 * [residualText] is [ResidualText] formatting. Describes the marker detector only: the pose is ESTIMATED from an assumed
 * camera, never an accuracy.
 */
data class DetectionStatus(
    val kind: DetectionStatusKind,
    val state: RegistrationState,
    val markerCount: Int,
    val residualText: String,
    val framesAnalysed: Long,
    /** Whole seconds since the last frame (or since detection started when none arrived); meaningful for STALLED. */
    val stalledSeconds: Long,
)

object DetectionStatusLogic {
    const val STALL_MS = 3_000L

    /**
     * [msSinceLastFrame] is the age of the newest analysed frame, or the time since detection was switched on while no frame
     * has arrived yet. Registration is ignored while OFF and while STALLED (it would be stale).
     */
    fun of(detecting: Boolean, registration: Registration, framesAnalysed: Long, msSinceLastFrame: Long, gatePx: Double, stallMs: Long = STALL_MS): DetectionStatus {
        val age = msSinceLastFrame.coerceAtLeast(0)
        val kind = when {
            !detecting -> DetectionStatusKind.OFF
            age > stallMs -> DetectionStatusKind.STALLED
            else -> DetectionStatusKind.RUNNING
        }
        val live = kind == DetectionStatusKind.RUNNING
        return DetectionStatus(
            kind = kind,
            state = if (live) registration.state else RegistrationState.UNREGISTERED,
            markerCount = if (live) registration.markerCount.coerceAtLeast(0) else 0,
            residualText = ResidualText.of(if (live) registration.residualPx else null, gatePx),
            framesAnalysed = if (detecting) framesAnalysed.coerceAtLeast(0) else 0,
            stalledSeconds = if (kind == DetectionStatusKind.STALLED) age / 1000 else 0,
        )
    }
}
