package com.travelogue.app.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.travelogue.app.core.location.AddressParts
import com.travelogue.app.core.location.AddressText
import com.travelogue.app.domain.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Where the phone is, with the address there when one could be found. */
data class Here(val point: GeoPoint, val address: AddressParts?) {
    /** "Punnamada Jetty, Alappuzha", or the coordinates when there is no address. */
    val headline: String get() = address?.let(AddressText::headline) ?: AddressText.coordinates(point.latitude, point.longitude)
    val region: String? get() = address?.let(AddressText::region)
    /** What is saved as a place's address. */
    val fullAddress: String get() = address?.let(AddressText::full).orEmpty()
    /** For an address field: the full address, or failing that whatever there is to say. */
    val addressLine: String get() = fullAddress.ifBlank { headline }
}

/**
 * Finds where the phone is for a check-in, using the phone's own location and address lookup. It
 * asks once, only when a check-in is opened, and keeps nothing.
 */
class HereFinder(private val context: Context) {

    /** True once the user has allowed location (precise or approximate). */
    fun allowed(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Null when location is off, not allowed, or no position came back in time. */
    suspend fun find(): Here? {
        if (!allowed()) return null
        // runCatching also catches being cancelled: stop here rather than hand back a result nobody waits for.
        val at = runCatching { locate() }.getOrNull().also { currentCoroutineContext().ensureActive() } ?: return null
        val address = runCatching { withTimeoutOrNull(ADDRESS_WAIT) { lookUp(at.latitude, at.longitude) } }.getOrNull()
        currentCoroutineContext().ensureActive()
        return Here(GeoPoint(at.latitude, at.longitude), address)
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private suspend fun locate(): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (!LocationManagerCompat.isLocationEnabled(manager)) return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            // Satellites need the precise permission.
            if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) add(LocationManager.GPS_PROVIDER)
        }.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return null

        // Whichever source answers first; indoors the satellites may never answer.
        val fresh = withTimeoutOrNull(LOCATION_WAIT) {
            channelFlow { providers.forEach { p -> launch { current(manager, p)?.let { send(it) } } } }.firstOrNull()
        }
        if (fresh != null) return fresh
        // Failing that, a position the phone worked out in the last few minutes.
        val cutoff = System.currentTimeMillis() - RECENT
        return providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.filter { it.time >= cutoff }.maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private suspend fun current(manager: LocationManager, provider: String): Location? = suspendCancellableCoroutine { cont ->
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        runCatching {
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { location ->
                if (cont.isActive) cont.resume(location)
            }
        }.onFailure { if (cont.isActive) cont.resume(null) }
    }

    private suspend fun lookUp(latitude: Double, longitude: Double): AddressParts? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        val found: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) { if (cont.isActive) cont.resume(addresses) }
                    override fun onError(errorMessage: String?) { if (cont.isActive) cont.resume(emptyList()) }
                })
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocation(latitude, longitude, 1) }.getOrNull().orEmpty()
            }
        }
        val a = found.firstOrNull() ?: return null
        return AddressParts(
            feature = a.featureName,
            street = a.thoroughfare,
            neighbourhood = a.subLocality,
            town = a.locality ?: a.subAdminArea,
            state = a.adminArea,
            country = a.countryName,
            line = if (a.maxAddressLineIndex >= 0) a.getAddressLine(0) else null,
        )
    }

    private companion object {
        const val LOCATION_WAIT = 12_000L
        const val ADDRESS_WAIT = 8_000L
        const val RECENT = 10 * 60_000L
    }
}
