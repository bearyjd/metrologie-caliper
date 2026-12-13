package io.github.bearyjd.metrologie.assist

import android.content.Context
import io.github.bearyjd.metrologie.feature.projects.LookupFailure
import io.github.bearyjd.metrologie.feature.projects.PhoneAssist
import io.github.bearyjd.metrologie.feature.projects.PhoneSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/**
 * Opt-in phone lookup against the Gemini API (ADR-0014, arcore flavour only). The user supplies the key; it is kept
 * in app-private storage and sent only in the `x-goog-api-key` header, never logged or put in a URL. Failures are
 * reported with fixed messages only (never the key or server text). Cancelling the caller drops the connection.
 * The model id is a setting because Google's model names change; the default is a guess to be checked (HYPOTHESIS).
 */
internal class GeminiPhoneAssist(context: Context, private val model: () -> String = { DEFAULT_MODEL }) : PhoneAssist {
    private val prefs = context.applicationContext.getSharedPreferences("online_assist", Context.MODE_PRIVATE)

    override fun hasKey(): Boolean = !prefs.getString(KEY, null).isNullOrBlank()
    override fun saveKey(key: String): Boolean {
        val k = key.trim()
        if (!KEY_SHAPE.matches(k)) return false
        prefs.edit().putString(KEY, k).apply()
        return true
    }
    override fun forgetKey() { prefs.edit().remove(KEY).apply() }

    override suspend fun identify(jpeg: ByteArray): Result<PhoneSpec> = withContext(Dispatchers.IO) {
        val key = prefs.getString(KEY, null)?.takeIf { KEY_SHAPE.matches(it) } ?: return@withContext Result.failure(LookupFailure("No key is stored."))
        val conn = AtomicReference<HttpURLConnection?>(null)
        val handle = coroutineContext.job.invokeOnCompletion { if (it != null) conn.get()?.disconnect() } // Cancel really stops the upload
        try {
            val m = model().trim()
            if (!m.matches(Regex("[A-Za-z0-9._-]{1,64}"))) return@withContext Result.failure(LookupFailure("The model name is not valid."))
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent").openConnection() as HttpURLConnection
            conn.set(c)
            c.instanceFollowRedirects = false // the key header must never follow a redirect to another host
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 45_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(GeminiWire.request(jpeg).toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) return@withContext Result.failure(LookupFailure(when (code) {
                400, 401, 403 -> "The service refused the request. Check the key and the model name (code $code)."
                429 -> "The service is rate limiting this key. Try later."
                else -> "The service answered with code $code."
            }))
            val body = c.inputStream.use { ins ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = ins.read(chunk); if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > MAX_RESPONSE) return@withContext Result.failure(LookupFailure("The answer was too large."))
                }
                buf.toString(Charsets.UTF_8.name())
            }
            GeminiWire.parse(body)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!coroutineContext.job.isActive) throw CancellationException("cancelled")
            Result.failure(LookupFailure("Could not reach the service. Check the connection."))
        } finally {
            handle.dispose()
            conn.get()?.disconnect()
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash-lite"
        private const val KEY = "key"
        private const val MAX_RESPONSE = 1_000_000
        private val KEY_SHAPE = Regex("[A-Za-z0-9_-]{20,100}")
    }
}
