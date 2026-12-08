package io.github.bearyjd.metrologie.feature.viewfinder

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CameraRuntimeTest {
    @Test fun startsOk() {
        val r = CameraRuntime()
        assertFalse(r.failed)
        assertEquals(0, r.attempt)
    }

    @Test fun failThenRetryReturnsToOkWithNewKey() {
        val failed = CameraRuntime().fail()
        assertTrue(failed.failed)
        assertEquals(CameraFailure.Runtime, failed.failure)
        val retried = failed.retry()
        assertFalse(retried.failed)
        assertEquals(1, retried.attempt)
    }

    @Test fun retryWhenOkIsNoOpAndKeyDoesNotChange() {
        val r = CameraRuntime()
        assertEquals(r, r.retry())
    }

    @Test fun repeatedFailuresKeepBumpingKey() {
        val r = CameraRuntime().fail().retry().fail().retry()
        assertEquals(2, r.attempt)
        assertFalse(r.failed)
    }

    @Test fun failKeepsAttempt() = assertEquals(3, CameraRuntime(attempt = 3).fail().attempt)
}
