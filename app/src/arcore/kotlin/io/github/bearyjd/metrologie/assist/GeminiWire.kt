package io.github.bearyjd.metrologie.assist

import io.github.bearyjd.metrologie.feature.projects.LookupFailure
import io.github.bearyjd.metrologie.feature.projects.PhoneSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * Request and response JSON for Gemini `models/{model}:generateContent` (field names read from Google's API reference
 * on 2026-12-13, see docs/sources/). No network here, so it is unit-testable. The reply is parsed strictly and every
 * number goes through [PhoneSpec.problem] before use.
 */
internal object GeminiWire {
    const val PROMPT = "Identify the phone in the photo. Reply with JSON only, no other text: " +
        "{\"name\": string, \"length_mm\": number, \"width_mm\": number, \"thickness_mm\": number} " +
        "using the manufacturer's published outer dimensions of that exact model in millimetres " +
        "(length is the long side, width the short side, thickness without the camera bump if the maker lists it that way). " +
        "If you cannot tell the exact model, reply {\"name\": \"\"}. Do not guess."

    fun request(jpeg: ByteArray): String = buildJsonObject {
        put("contents", buildJsonArray {
            add(buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", PROMPT) })
                    add(buildJsonObject {
                        put("inlineData", buildJsonObject {
                            put("mimeType", "image/jpeg")
                            put("data", Base64.getEncoder().encodeToString(jpeg))
                        })
                    })
                })
            })
        })
        put("generationConfig", buildJsonObject { put("responseMimeType", "application/json"); put("temperature", 0) })
    }.toString()

    fun parse(response: String): Result<PhoneSpec> = runCatching { parseOrThrow(response) }.recoverCatching { e ->
        throw if (e is LookupFailure) e else LookupFailure("The answer was not in the expected form.")
    }

    private fun parseOrThrow(response: String): PhoneSpec {
        val root = Json.parseToJsonElement(response).jsonObject
        val text = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }?.joinToString("")
            ?: throw LookupFailure("The service returned no answer.")
        val obj = Json.parseToJsonElement(stripFence(text)).jsonObject
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (name.isEmpty()) throw LookupFailure("The service could not tell which phone this is.")
        fun num(k: String) = (obj[k] as? JsonPrimitive)?.doubleOrNull ?: throw LookupFailure("The answer has no usable $k.")
        val spec = PhoneSpec(name.take(80), num("length_mm"), num("width_mm"), num("thickness_mm"))
        spec.problem()?.let { throw LookupFailure("The answer does not look like a phone size ($it).") }
        return spec
    }

    private fun stripFence(t: String): String {
        val s = t.trim()
        if (!s.startsWith("```")) return s
        return s.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }
}
