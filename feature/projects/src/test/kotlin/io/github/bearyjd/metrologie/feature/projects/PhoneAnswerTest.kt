package io.github.bearyjd.metrologie.feature.projects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAnswerTest {
    @Test fun readsJsonInsideProseAndFences() {
        val t = "Sure! Here you go:\n```json\n{\"name\": \"Example 1\", \"length_mm\": 160.2, \"width_mm\": 76.1, \"thickness_mm\": 8.4}\n```\nHope that helps."
        val s = PhoneAnswer.parse(t).getOrThrow()
        assertEquals("Example 1", s.name); assertEquals(76.1, s.widthMm, 0.0)
    }
    @Test fun refusalsAndNonsenseFailWithFixedText() {
        for (t in listOf("", "I cannot tell.", "{\"name\":\"\"}", "{\"name\":\"A\",\"length_mm\":16,\"width_mm\":7,\"thickness_mm\":0.8}", "{\"name\":\"A\",\"length_mm\":\"x\"}", "{broken")) {
            val e = PhoneAnswer.parse(t).exceptionOrNull()
            assertTrue(t, e is LookupFailure)
            assertFalse("broken" in e!!.message.orEmpty())
        }
    }
}
