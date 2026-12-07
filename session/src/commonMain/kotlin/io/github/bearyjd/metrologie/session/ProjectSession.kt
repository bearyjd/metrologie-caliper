package io.github.bearyjd.metrologie.session

import kotlinx.coroutines.flow.StateFlow

/**
 * The only thing UI feature modules depend on (ARCHITECTURE 3.1). It owns one writer for the open project, the
 * instrument pipeline and the planning loop; the UI renders [state] and sends [UserEvent]s.
 *
 * - [state] is a hot `StateFlow` of an immutable [SessionViewState] with a monotonic `revision`.
 * - [send] is the single entry point for commands. It suspends until the command has been applied and flushed to
 *   the ledgers (or refused), returns a [CommandResult], and the new state is already on [state] when it returns.
 * - All mutation is serialised: concurrent calls and instrument events queue behind one lock, so ledger sequence
 *   numbers and hash chains are consecutive and the view is never half-updated.
 *
 * Determinism: given the same clock readings, ids and instrument frames the session writes byte-identical ledgers.
 */
public interface ProjectSession {
    public val state: StateFlow<SessionViewState>

    public suspend fun send(event: UserEvent): CommandResult

    /** Flushes raw frames, disconnects instruments and closes the open project. The session cannot be reused. */
    public suspend fun shutdown()

    public companion object {
        /** Creates the session and publishes the first state (project list, instrument offers). */
        public fun create(config: SessionConfig): ProjectSession = DefaultProjectSession(config).also { it.start() }
    }
}
