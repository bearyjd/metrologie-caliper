package io.github.bearyjd.metrologie.perception

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Tiny non-suspending mutual-exclusion lock for providers, usable from common code (no `java.*`, no `synchronized`).
 * Critical sections must be short and must not suspend or call back into user code. A CAS on a [MutableStateFlow] is the
 * only primitive needed; contention here is a few field writes between a detector thread and a timer.
 * NOT reentrant (a nested [withLock] deadlocks), unfair and without backoff: keep it to a few plain field writes.
 */
public class PerceptionLock {
    private val held = MutableStateFlow(false)

    public inline fun <T> withLock(block: () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    @PublishedApi internal fun acquire() {
        while (!held.compareAndSet(false, true)) { /* spin: sections are a few writes */ }
    }

    @PublishedApi internal fun release() {
        held.value = false
    }
}
