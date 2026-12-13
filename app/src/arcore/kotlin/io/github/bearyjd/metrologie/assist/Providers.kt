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
 * The services the user may bring a key for (ADR-0014). The provider is recognised from the key's own prefix so the
 * user never has to choose. Request shapes were read from each vendor's docs on 2026-12-13 through a fetch tool and
 * are UNVERIFIED against the live services (docs/sources/). Model ids and the Anthropic API version are constants to
 * check, not recommendations.
 */
internal enum class Provider(val label: String, val defaultModel: String) {
    GEMINI("Gemini", "gemini-2.5-flash-lite"),
    CLAUDE("Claude", "claude-haiku-5-5"),
    OPENAI("OpenAI", "gpt-5.4-mini");

    fun url(model: String): String = when (this) {
        GEMINI -> "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        CLAUDE -> "https://api.anthropic.com/v1/messages"
        OPENAI -> "https://api.openai.com/v1/responses"
    }

    fun headers(key: String): Map<String, String> = when (this) {
        GEMINI -> mapOf("x-goog-api-key" to key)
        CLAUDE -> mapOf("x-api-key" to key, "anthropic-version" to ANTHROPIC_VERSION)
        OPENAI -> mapOf("Authorization" to "Bearer $key")
    }

    fun request(jpeg: ByteArray, model: String): String = when (this) {
        GEMINI -> GeminiWire.request(jpeg)
        CLAUDE -> ClaudeWire.request(jpeg, model)
        OPENAI -> OpenAiWire.request(jpeg, model)
    }

    fun parse(response: String): Result<PhoneSpec> = when (this) {
        GEMINI -> GeminiWire.parse(response)
        CLAUDE -> ClaudeWire.parse(response)
        OPENAI -> OpenAiWire.parse(response)
    }

    companion object {
        const val ANTHROPIC_VERSION = "2026-10-21"
        private val SHAPE = Regex("[A-Za-z0-9_-]{20,200}")

        /** Null when [key] is not shaped like any supported key; the text is never echoed. */
        fun detect(key: String): Provider? = when {
            !SHAPE.matches(key) -> null
            key.startsWith("sk-ant-") -> CLAUDE
            key.startsWith("sk-") -> OPENAI
            key.startsWith("AIza") -> GEMINI
            else -> null
        }
    }
}

private val noAnswer = LookupFailure("The service returned no answer.")

private fun fromText(extract: () -> String?): Result<PhoneSpec> = runCatching { extract() ?: throw noAnswer }
    .fold(onSuccess = { PhoneAnswer.parse(it) }, onFailure = { Result.failure(if (it is LookupFailure) it else LookupFailure("The answer was not in the expected form.")) })

internal object ClaudeWire {
    fun request(jpeg: ByteArray, model: String): String = buildJsonObject {
        put("model", model)
        put("max_tokens", 300)
        put("messages", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "image")
                        put("source", buildJsonObject { put("type", "base64"); put("media_type", "image/jpeg"); put("data", Base64.getEncoder().encodeToString(jpeg)) })
                    })
                    add(buildJsonObject { put("type", "text"); put("text", PhoneAnswer.PROMPT) })
                })
            })
        })
    }.toString()

    fun parse(response: String): Result<PhoneSpec> = fromText {
        (Json.parseToJsonElement(response).jsonObject["content"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.takeIf { b -> b["type"]?.jsonPrimitive?.contentOrNull == "text" }?.get("text")?.jsonPrimitive?.contentOrNull }
            ?.joinToString("")?.takeIf { it.isNotBlank() }
    }
}

internal object OpenAiWire {
    fun request(jpeg: ByteArray, model: String): String = buildJsonObject {
        put("model", model)
        put("store", false) // ask the service not to keep the request (documented parameter)
        put("input", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", buildJsonArray {
                    add(buildJsonObject { put("type", "input_text"); put("text", PhoneAnswer.PROMPT) })
                    add(buildJsonObject { put("type", "input_image"); put("image_url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg)) })
                })
            })
        })
    }.toString()

    /** Text of every `output_text` part under `output[].content[]`; the top-level response shape was not on the pages read (UNVERIFIED). */
    fun parse(response: String): Result<PhoneSpec> = fromText {
        (Json.parseToJsonElement(response).jsonObject["output"] as? JsonArray)
            ?.flatMap { (it as? JsonObject)?.get("content")?.jsonArray ?: JsonArray(emptyList()) }
            ?.mapNotNull { (it as? JsonObject)?.takeIf { p -> p["type"]?.jsonPrimitive?.contentOrNull == "output_text" }?.get("text")?.jsonPrimitive?.contentOrNull }
            ?.joinToString("")?.takeIf { it.isNotBlank() }
    }
}
