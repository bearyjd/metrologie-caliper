package io.github.bearyjd.metrologie.feature.projects

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The question asked of any assistant (a chat app the user pastes from, or an API) and the strict reader for its
 * answer. An answer is a claim about a model number: it is checked by [PhoneSpec.problem] and then shown for the user
 * to confirm. Failure texts are fixed sentences; nothing from the answer is echoed.
 */
object PhoneAnswer {
    const val PROMPT = "Identify the phone in the photo. Reply with JSON only, no other text: " +
        "{\"name\": string, \"length_mm\": number, \"width_mm\": number, \"thickness_mm\": number} " +
        "using the manufacturer's published outer dimensions of that exact model in millimetres " +
        "(length is the long side, width the short side, thickness without the camera bump if the maker lists it that way). " +
        "If you cannot tell the exact model, reply {\"name\": \"\"}. Do not guess."

    /** Reads the first JSON object in [text] (chat apps wrap answers in prose or code fences). */
    fun parse(text: String): Result<PhoneSpec> = runCatching { parseOrThrow(text) }.recoverCatching { e ->
        throw if (e is LookupFailure) e else LookupFailure("The answer was not in the expected form.")
    }

    private fun parseOrThrow(text: String): PhoneSpec {
        val a = text.indexOf('{'); val b = text.lastIndexOf('}')
        if (a < 0 || b <= a) throw LookupFailure("No answer in the expected form was found.")
        val obj = Json.parseToJsonElement(text.substring(a, b + 1)).jsonObject
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (name.isEmpty()) throw LookupFailure("The assistant could not tell which phone this is.")
        fun num(k: String) = (obj[k] as? JsonPrimitive)?.doubleOrNull ?: throw LookupFailure("The answer has no usable $k.")
        val spec = PhoneSpec(name.take(80), num("length_mm"), num("width_mm"), num("thickness_mm"))
        spec.problem()?.let { throw LookupFailure("The answer does not look like a phone size ($it).") }
        return spec
    }
}
