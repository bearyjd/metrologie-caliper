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
 * Which service is used follows from the key's prefix ([Provider.detect]); model ids are per-provider constants to check.
 */
internal class OnlinePhoneAssist(context: Context) : PhoneAssist {
    private val prefs = context.applicationContext.getSharedPreferences("online_assist", Context.MODE_PRIVATE)

    override fun hasKey(): Boolean = !prefs.getString(KEY, null).isNullOrBlank()
    override fun saveKey(key: String): Boolean {
        val k = key.trim()
        if (Provider.detect(k) == null) return false
        prefs.edit().putString(KEY, k).apply()
        return true
    }
    override fun forgetKey() { prefs.edit().remove(KEY).apply() }
    override fun serviceName(): String? = prefs.getString(KEY, null)?.let { Provider.detect(it)?.label }

    override suspend fun identify(jpeg: ByteArray): Result<PhoneSpec> = withContext(Dispatchers.IO) {
        val key = prefs.getString(KEY, null)?.takeIf { Provider.detect(it) != null } ?: return@withContext Result.failure(LookupFailure("No key is stored."))
        val provider = Provider.detect(key)!!
        val conn = AtomicReference<HttpURLConnection?>(null)
        val handle = coroutineContext.job.invokeOnCompletion { if (it != null) conn.get()?.disconnect() } // Cancel really stops the upload
        try {
            val m = provider.defaultModel
            val c = URL(provider.url(m)).openConnection() as HttpURLConnection
            conn.set(c)
            c.instanceFollowRedirects = false // the key header must never follow a redirect to another host
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 45_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            provider.headers(key).forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(provider.request(jpeg, m).toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) return@withContext Result.failure(LookupFailure(when (code) {
                400, 401, 403 -> "The service refused the request. Check the key (and that the account can use this service) (code $code)."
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
            provider.parse(body)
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
        private const val KEY = "key"
        private const val MAX_RESPONSE = 1_000_000
    }
}
