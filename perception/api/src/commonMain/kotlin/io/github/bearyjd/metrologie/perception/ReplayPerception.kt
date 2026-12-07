package io.github.bearyjd.metrologie.perception

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate

/**
 * Test and replay provider: frames and registration are pushed by the caller (a recorded session, a unit test, a
 * preview). It performs no detection. Used by contract tests that every provider must pass.
 */
public class ReplayPerception(
    override val capabilities: Capabilities = Capabilities(setOf(Capability.MARKER_TRACKING), "replay", "0"),
) : SpatialPerception {
    private val frameBus = MutableSharedFlow<PerceptionFrame>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    private val tracking = MutableStateFlow(TrackingState.STOPPED)
    private val reg = MutableStateFlow(Registration.NONE)
    private val lock = PerceptionLock()
    private var started = false // guarded by lock

    override val frames: Flow<PerceptionFrame> get() = frameBus.conflate()
    override val trackingState: StateFlow<TrackingState> = tracking.asStateFlow()
    override val registration: StateFlow<Registration> = reg.asStateFlow()

    override suspend fun start(config: PerceptionConfig): StartResult {
        if (config.allowNetwork) return StartResult.Error("network features are not supported")
        lock.withLock { started = true; tracking.value = TrackingState.LOST }
        return StartResult.Ok
    }

    override suspend fun pause() { lock.withLock { tracking.value = TrackingState.STOPPED } }
    override suspend fun resume() { lock.withLock { if (started) tracking.value = TrackingState.LOST } }
    override fun close() { lock.withLock { started = false; tracking.value = TrackingState.STOPPED; reg.value = Registration.NONE } }

    /** Pushes a scripted frame and the registration it implies. Ignored unless started and not paused. */
    public fun push(frame: PerceptionFrame, registration: Registration) {
        lock.withLock {
            if (tracking.value == TrackingState.STOPPED) return
            tracking.value = frame.tracking
            reg.value = registration
            frameBus.tryEmit(frame)
        }
    }
}
