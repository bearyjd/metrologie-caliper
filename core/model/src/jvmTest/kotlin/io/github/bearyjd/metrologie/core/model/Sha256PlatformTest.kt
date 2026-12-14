package io.github.bearyjd.metrologie.core.model

import java.security.MessageDigest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

class Sha256PlatformTest {
    @Test fun agreesWithThePlatformDigestAtEveryLengthAroundTheBlockBoundaries() {
        for (length in (0..200).toList() + 4096 + 65_537) {
            val data = Random(length).nextBytes(length)
            assertContentEquals(MessageDigest.getInstance("SHA-256").digest(data), Sha256.digest(data), "length $length")
        }
    }
}
