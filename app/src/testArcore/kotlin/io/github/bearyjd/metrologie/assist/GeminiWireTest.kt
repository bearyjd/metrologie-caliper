package io.github.bearyjd.metrologie.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiWireTest {
    private fun reply(text: String) = """{"candidates":[{"content":{"parts":[{"text":${kotlinx.serialization.json.JsonPrimitive(text)}}]}}]}"""

    @Test fun requestCarriesOnlyPromptAndImage() {
        val r = GeminiWire.request(byteArrayOf(1, 2, 3))
        assertTrue("\"inlineData\"" in r && "\"mimeType\":\"image/jpeg\"" in r && "AQID" in r)
        assertFalse("key" in r.lowercase().replace("keyword", ""))
    }

    @Test fun goodAnswerParses() {
        val s = GeminiWire.parse(reply("""{"name":"Example 1","length_mm":160.2,"width_mm":76.1,"thickness_mm":8.4}""")).getOrThrow()
        assertEquals(160.2, s.lengthMm, 0.0); assertEquals("Example 1", s.name)
    }

    @Test fun fencedAnswerParses() {
        assertTrue(GeminiWire.parse(reply("```json\n{\"name\":\"A\",\"length_mm\":150,\"width_mm\":70,\"thickness_mm\":8}\n```")).isSuccess)
    }

    @Test fun refusalsAndNonsenseAreFailures() {
        assertTrue(GeminiWire.parse(reply("""{"name":""}""")).isFailure)
        assertTrue(GeminiWire.parse(reply("""{"name":"A","length_mm":16,"width_mm":7,"thickness_mm":0.8}""")).isFailure)
        assertTrue(GeminiWire.parse(reply("""{"name":"A","length_mm":"long","width_mm":7,"thickness_mm":8}""")).isFailure)
        assertTrue(GeminiWire.parse(reply("not json")).isFailure)
        assertTrue(GeminiWire.parse("""{"candidates":[]}""").isFailure)
        assertTrue(GeminiWire.parse("""{"error":{"code":400}}""").isFailure)
    }

    @Test fun failureTextNeverEchoesServerContent() {
        val e = GeminiWire.parse("secret-looking <html>junk").exceptionOrNull()!!
        assertTrue(e is io.github.bearyjd.metrologie.feature.projects.LookupFailure)
        assertFalse("junk" in e.message.orEmpty())
    }
}
