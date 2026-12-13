package io.github.bearyjd.metrologie.assist

import android.content.Context
import io.github.bearyjd.metrologie.feature.projects.PhoneAssist
import io.github.bearyjd.metrologie.feature.projects.PhoneSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opt-in phone lookup against the Gemini API (ADR-0014, arcore flavour only). The user supplies the key; it is kept
 * in app-private storage and sent only in the `x-goog-api-key` header, never logged or put in a URL. The model id is a
 * setting because Google's model names change; the default is a guess to be checked (HYPOTHESIS), not a recommendation.
 */
internal class GeminiPhoneAssist(context: Context, private val model: () -> String = { DEFAULT_MODEL }) : PhoneAssist {
    private val prefs = context.applicationContext.getSharedPreferences("online_assist", Context.MODE_PRIVATE)

    override fun hasKey(): Boolean = !prefs.getString(KEY, null).isNullOrBlank()
    override fun saveKey(key: String) { prefs.edit().putString(KEY, key.trim()).apply() }
    override fun forgetKey() { prefs.edit().remove(KEY).apply() }

    override suspend fun identify(jpeg: ByteArray): Result<PhoneSpec> = withContext(Dispatchers.IO) {
        val key = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() } ?: return@withContext Result.failure(IllegalStateException("no key stored"))
        runCatching {
            val m = model().trim()
            require(m.matches(Regex("[A-Za-z0-9._-]{1,64}"))) { "bad model id" }
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 15_000
                c.readTimeout = 45_000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("x-goog-api-key", key)
                c.outputStream.use { it.write(GeminiWire.request(jpeg).toByteArray()) }
                val code = c.responseCode
                if (code !in 200..299) error(when (code) {
                    400, 401, 403 -> "the service refused the request (check the key and model name), code $code"
                    429 -> "the service is rate limiting this key, try later"
                    else -> "the service answered with code $code"
                })
                GeminiWire.parse(c.inputStream.bufferedReader().use { it.readText() }).getOrThrow()
            } finally {
                c.disconnect()
            }
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash-lite"
        private const val KEY = "key"
    }
}
