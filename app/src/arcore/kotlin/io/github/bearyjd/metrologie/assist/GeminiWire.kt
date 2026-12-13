package io.github.bearyjd.metrologie.assist

import io.github.bearyjd.metrologie.feature.projects.LookupFailure
import io.github.bearyjd.metrologie.feature.projects.PhoneAnswer
import io.github.bearyjd.metrologie.feature.projects.PhoneSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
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
    private const val PROMPT = PhoneAnswer.PROMPT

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

    fun parse(response: String): Result<PhoneSpec> = runCatching {
        val root = Json.parseToJsonElement(response).jsonObject
        (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }?.joinToString("")
            ?: throw LookupFailure("The service returned no answer.")
    }.fold(onSuccess = { PhoneAnswer.parse(it) }, onFailure = { Result.failure(if (it is LookupFailure) it else LookupFailure("The answer was not in the expected form.")) })
}
