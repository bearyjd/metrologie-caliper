package io.github.bearyjd.metrologie.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersTest {
    private val answer = """{"name":"Example 1","length_mm":160.2,"width_mm":76.1,"thickness_mm":8.4}"""
    private fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()

    @Test fun providerFollowsKeyPrefixAndOddKeysAreRefused() {
        assertEquals(Provider.CLAUDE, Provider.detect("sk-ant-api03-abcdefghijklmnopqrstu"))
        assertEquals(Provider.OPENAI, Provider.detect("sk-proj-abcdefghijklmnopqrstuvwx"))
        assertEquals(Provider.GEMINI, Provider.detect("AIzaSyabcdefghijklmnopqrstuvwxyz0123"))
        assertNull(Provider.detect("short"))
        assertNull(Provider.detect("hunter2hunter2hunter2hunter2"))
        assertNull(Provider.detect("sk-ant-has space inside-abcdefghij"))
    }

    @Test fun claudeRequestAndReply() {
        val r = ClaudeWire.request(byteArrayOf(1, 2, 3), "m")
        assertTrue("\"media_type\":\"image/jpeg\"" in r && "\"type\":\"base64\"" in r && "AQID" in r && "\"max_tokens\":300" in r)
        val s = ClaudeWire.parse("""{"content":[{"type":"text","text":${q("Here: $answer")}}]}""").getOrThrow()
        assertEquals("Example 1", s.name)
        assertTrue(ClaudeWire.parse("""{"content":[]}""").isFailure)
    }

    @Test fun openAiRequestAndReply() {
        val r = OpenAiWire.request(byteArrayOf(1, 2, 3), "m")
        assertTrue("\"input_image\"" in r && "data:image/jpeg;base64,AQID" in r && "\"store\":false" in r)
        val s = OpenAiWire.parse("""{"output":[{"type":"message","content":[{"type":"output_text","text":${q(answer)}}]}]}""").getOrThrow()
        assertEquals(160.2, s.lengthMm, 0.0)
        assertTrue(OpenAiWire.parse("""{"output":[]}""").isFailure)
    }

    @Test fun headersCarryTheKeyOnlyWhereTheVendorExpectsIt() {
        for (p in Provider.values()) {
            assertFalse("key" in p.url(p.defaultModel).lowercase().substringAfter("?", ""))
            assertTrue(p.headers("K").values.any { "K" in it })
        }
    }
}
