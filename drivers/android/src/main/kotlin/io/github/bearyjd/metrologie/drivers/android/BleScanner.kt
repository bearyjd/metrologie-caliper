package io.github.bearyjd.metrologie.drivers.android

import com.juul.kable.Filter
import com.juul.kable.PlatformAdvertisement
import com.juul.kable.Scanner
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.AdvertMatcher
import io.github.bearyjd.metrologie.drivers.api.DeviceScanner
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/**
 * BLE scanner with `neverForLocation` semantics: it needs `BLUETOOTH_SCAN` (runtime) only, never location, which
 * is why the manifest fragment sets `usesPermissionFlags="neverForLocation"`. The consequence (BLUETOOTH_PROTOCOLS
 * section 5.1) is that beacon-style adverts may be filtered by the OS, so every matcher targets named, connectable
 * instruments. Name-prefix and service-UUID matchers are pushed down to the OS scan filter; all matchers are applied
 * again on the client, which is how service-data and name-contains matchers work.
 *
 * Sylvac recommends passive scanning; Android's public scan API has no passive mode, so this scans with the library
 * default. Call only after [BlePermissions] reports the scan permission as granted.
 *
 * UNVERIFIED on hardware (Pixel 10 Pro Fold / GrapheneOS): filter behaviour, whether `neverForLocation` hides
 * the Sylvac advertisement, advertising-interval effects (about 7 s idle per vendor docs).
 */
@OptIn(ExperimentalUuidApi::class)
class BleScanner : DeviceScanner {
    override fun scan(matchers: List<AdvertMatcher>): Flow<Advert> {
        val scanner = Scanner {
            val osFilters = matchers.filter { it is AdvertMatcher.NamePrefix || it is AdvertMatcher.ServiceUuid }
            if (osFilters.isNotEmpty() && osFilters.size == matchers.size) {
                filters {
                    for (m in osFilters) match {
                        when (m) {
                            is AdvertMatcher.NamePrefix -> name = Filter.Name.Prefix(m.prefix)
                            is AdvertMatcher.ServiceUuid -> services = listOf(Uuid.parse(io.github.bearyjd.metrologie.drivers.api.Uuids.normalize(m.uuid)))
                            else -> {}
                        }
                    }
                }
            }
        }
        return scanner.advertisements
            .map { it.toAdvert() }
            .filter { a -> matchers.isEmpty() || matchers.any { it.matches(a) } }
    }

    private fun PlatformAdvertisement.toAdvert(): Advert =
        AdParser.toAdvert(address, name ?: peripheralName, rssi, isConnectable, bytes)
}
