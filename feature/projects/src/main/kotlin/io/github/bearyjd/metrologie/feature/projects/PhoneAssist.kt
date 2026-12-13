package io.github.bearyjd.metrologie.feature.projects

/**
 * Optional online helper that names a phone from a photo and reports its published size (ADR-0014).
 * Only the `arcore` flavour provides one; `foss` and `airgap` pass null and contain no network code.
 * The answer is a claim to be confirmed by the user, never a measurement.
 */
interface PhoneAssist {
    /** True once the user has stored a key. */
    fun hasKey(): Boolean
    fun saveKey(key: String)
    fun forgetKey()

    /** Sends [jpeg] (already downscaled, no EXIF) to the service. Only call after the user agreed to that exact upload. */
    suspend fun identify(jpeg: ByteArray): Result<PhoneSpec>
}
