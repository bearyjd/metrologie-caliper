package io.github.bearyjd.metrologie.drivers.api

import kotlin.math.pow
import io.github.bearyjd.metrologie.core.model.TransportKind
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * One advertisement as seen by a scanner. Byte payloads are lower-case hex so the type has value equality and
 * is trivially serialisable. [address] may rotate (private addresses); do not treat it as identity.
 */
data class Advert(
    val address: String,
    val name: String?,
    val flags: Int? = null,
    val serviceUuids: Set<String> = emptySet(),
    val serviceDataHex: Map<String, String> = emptyMap(),
    val manufacturerDataHex: Map<Int, String> = emptyMap(),
    val rssi: Int? = null,
    val connectable: Boolean? = null,
    val transport: TransportKind = TransportKind.BLE_GATT,
)

/** Advert-level match rule used both for scan filters and registry lookup. */
sealed interface AdvertMatcher {
    fun matches(advert: Advert): Boolean

    data class NamePrefix(val prefix: String) : AdvertMatcher {
        override fun matches(advert: Advert) = advert.name?.startsWith(prefix) == true
    }

    data class NameContains(val text: String, val ignoreCase: Boolean = true) : AdvertMatcher {
        override fun matches(advert: Advert) = advert.name?.contains(text, ignoreCase) == true
    }

    data class ServiceUuid(val uuid: String) : AdvertMatcher {
        override fun matches(advert: Advert) = Uuids.normalize(uuid) in advert.serviceUuids.map { Uuids.normalize(it) }
    }

    data class ServiceData(val uuid: String) : AdvertMatcher {
        override fun matches(advert: Advert) = advert.serviceDataHex.keys.any { Uuids.normalize(it) == Uuids.normalize(uuid) }
    }
}

/** Platform scanner. Implementations must not require location permission (BLE `neverForLocation`). */
interface DeviceScanner {
    /** Hot scan until the collector cancels. Empty [matchers] means unfiltered (inspector use). */
    fun scan(matchers: List<AdvertMatcher> = emptyList()): Flow<Advert>
}

/**
 * Latest advert per address with first/last seen (monotonic nanos), for the add-instrument list.
 *
 * Not thread-safe: callers serialise [update], [prune] and [flush]. [entries] publishes an immutable list, but at most
 * once per [publishIntervalNanos] (and at once when a new address appears), so a busy scan costs O(1) per advert
 * instead of an O(n) list copy; call [flush] before reading [entries] when an up-to-date view is needed.
 */
class DeviceTable(private val publishIntervalNanos: Long = 200_000_000L) {
    data class Entry(val advert: Advert, val firstSeenNanos: Long, val lastSeenNanos: Long, val count: Int)

    private val map = LinkedHashMap<String, Entry>()
    private val state = MutableStateFlow<List<Entry>>(emptyList())
    private var lastPublishNanos = Long.MIN_VALUE
    private var dirty = false
    val entries: StateFlow<List<Entry>> get() = state
    val size: Int get() = map.size

    fun update(advert: Advert, nowNanos: Long) {
        val old = map[advert.address]
        // Keep the richer earlier name/service data when a later (scan-response-less) advert omits it.
        val merged = if (old == null) advert else advert.copy(
            name = advert.name ?: old.advert.name,
            serviceUuids = old.advert.serviceUuids + advert.serviceUuids,
            serviceDataHex = old.advert.serviceDataHex + advert.serviceDataHex,
            manufacturerDataHex = old.advert.manufacturerDataHex + advert.manufacturerDataHex,
        )
        map[advert.address] = Entry(merged, old?.firstSeenNanos ?: nowNanos, nowNanos, (old?.count ?: 0) + 1)
        dirty = true
        if (old == null || nowNanos - lastPublishNanos >= publishIntervalNanos) publish(nowNanos)
    }

    /** Drops entries not seen for [maxAgeNanos], except addresses in [keep] (e.g. connected devices that stopped advertising). */
    fun prune(nowNanos: Long, maxAgeNanos: Long, keep: Set<String> = emptySet()) {
        if (map.entries.removeAll { it.key !in keep && nowNanos - it.value.lastSeenNanos > maxAgeNanos }) dirty = true
        flush()
    }

    /** Publishes any pending change to [entries]. */
    fun flush() { if (dirty) publish(lastPublishNanos) }

    private fun publish(nowNanos: Long) {
        state.value = map.values.toList()
        lastPublishNanos = nowNanos
        dirty = false
    }
}

/** Exponential back-off without jitter (deterministic, testable). Attempts count from 1. */
data class BackoffPolicy(
    val initialMs: Long = 500,
    val factor: Double = 2.0,
    val maxMs: Long = 30_000,
    val maxAttempts: Int? = null,
) {
    init { require(initialMs > 0 && factor >= 1.0 && maxMs >= initialMs) }

    fun delayMs(attempt: Int): Long {
        // O(1): the exponent is clamped (factor^64 with factor >= 1 already exceeds any cap); Infinity clamps to maxMs.
        val exp = attempt.coerceIn(1, 65) - 1   // no Int overflow for any attempt
        val d = initialMs.toDouble() * factor.pow(exp)
        return d.coerceAtMost(maxMs.toDouble()).toLong().coerceAtMost(maxMs)
    }

    fun exhausted(attempt: Int): Boolean = maxAttempts != null && attempt > maxAttempts
}

/**
 * Reconnect supervision shared by every transport: connect, wait until the link drops, back off, repeat.
 * BLUETOOTH_PROTOCOLS section 7 policy: direct connect first, exponential back-off; the platform-specific
 * "autoConnect fallback" is the transport's concern.
 */
class ReconnectLoop(
    private val policy: BackoffPolicy = BackoffPolicy(),
    private val wait: suspend (Long) -> Unit = { delay(it) },
    /**
     * When true, a link that has been Ready at least once (or [run]'s `established`) never gives up on a plain
     * failure: it keeps retrying at the policy's capped delay ([BackoffPolicy.maxMs]) until cancelled or a
     * [TerminalTransportException]. A never-connected link still honours [BackoffPolicy.maxAttempts], so a wrong
     * address does not loop forever. Calipers auto power off, so an established link must outlive long sleeps.
     */
    private val retryForeverOnceEstablished: Boolean = false,
) {
    /**
     * [session] connects and suspends while the link is up; it calls `onReady` once usable and returns or throws
     * when the link is lost. Cancellation ends the loop. State changes are reported through [onState].
     */
    suspend fun run(onState: (LinkState) -> Unit, established: Boolean = false, session: suspend (onReady: () -> Unit) -> Unit) {
        var attempt = 0
        var everReady = established
        onState(LinkState.Connecting)
        while (true) {
            var reason: String? = null
            try {
                session { attempt = 0; everReady = true; onState(LinkState.Ready) }
                reason = "link closed"
            } catch (c: CancellationException) {
                throw c
            } catch (t: TerminalTransportException) {
                onState(LinkState.Lost(t.message ?: "terminal failure"))
                return
            } catch (t: Throwable) {
                reason = t.message ?: t::class.simpleName
            }
            if (attempt < Int.MAX_VALUE) attempt++   // saturate: delayMs is O(1) and capped
            if (!(retryForeverOnceEstablished && everReady) && policy.exhausted(attempt)) {
                onState(LinkState.Lost("gave up after ${attempt - 1} attempts: $reason"))
                return
            }
            val d = policy.delayMs(attempt)
            onState(LinkState.Reconnecting(attempt, d))
            wait(d)
            onState(LinkState.Connecting)
        }
    }
}
