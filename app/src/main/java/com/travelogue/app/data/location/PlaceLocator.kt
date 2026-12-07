package com.travelogue.app.data.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.util.Log
import com.travelogue.app.core.location.MapLinks
import com.travelogue.app.data.db.AppDatabase
import com.travelogue.app.data.db.entity.PlaceEntity
import com.travelogue.app.domain.GeoPoint
import com.travelogue.app.domain.TripRoutes
import com.travelogue.app.domain.point
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Collections
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Works out where a place is, so it can go on the trip's map without anyone typing coordinates.
 * In order: the position inside the place's map link, the long link behind a short one, and last a
 * lookup of its name and address with the phone's own geocoder. Each needs a connection except the
 * first; a place that can't be found is simply left without a position and tried again another day.
 */
class PlaceLocator(
    private val context: Context,
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val isOnline: () -> Boolean,
    private val canEdit: suspend (tripId: Long) -> Boolean,
) {
    private val places get() = db.placeDao()
    private val lock = Mutex()
    /** Places already tried this session, by what was tried, so a miss isn't looked up again on every visit. */
    private val tried: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** Lets a place be looked up afresh: its position was cleared on purpose ("Find it again"). */
    fun forget(placeId: Long) {
        synchronized(tried) { tried.removeAll { it.startsWith("$placeId|") } }
    }

    /** Finds and saves the position of every place of the trip that has none. Returns at once; work goes on behind. */
    fun fillMissing(tripId: Long) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!canEdit(tripId)) return@launch
                lock.withLock {
                    val trip = db.tripDao().get(tripId) ?: return@withLock
                    places.getForTrip(tripId).filter { it.point == null }.forEach { place ->
                        val key = "${place.id}|${place.name}|${place.address}|${place.mapsUrl}"
                        if (!tried.add(key)) return@forEach
                        val known = places.getForTrip(tripId).mapNotNull { it.point }
                        val found = find(place, trip.destination, known)
                        if (found == null) {
                            // Offline is not a miss: let the next visit try again.
                            if (!isOnline()) tried.remove(key)
                            return@forEach
                        }
                        // The place may have been edited or deleted while it was being looked up.
                        val fresh = places.get(place.id) ?: return@forEach
                        if (fresh.point == null) places.update(fresh.copy(latitude = found.latitude, longitude = found.longitude))
                    }
                }
            }.onFailure { Log.w(TAG, "locating places of trip $tripId failed", it) }
        }
    }

    /** The place's position from its link or name, or null. [near] are positions already known in the trip. */
    suspend fun find(place: PlaceEntity, tripDestination: String, near: List<GeoPoint>): GeoPoint? = withContext(Dispatchers.IO) {
        MapLinks.point(place.mapsUrl)?.let { return@withContext it }
        if (!isOnline()) return@withContext null
        if (MapLinks.isShort(place.mapsUrl)) expand(place.mapsUrl)?.let { return@withContext it }
        val query = geocodeQuery(place.name, place.address, tripDestination) ?: return@withContext null
        val hit = geocode(query) ?: return@withContext null
        // A name alone can match a namesake on another continent; one far from the rest of the trip is not it.
        if (near.isNotEmpty() && near.minOf { TripRoutes.distanceKm(it, hit) } > MAX_KM_FROM_TRIP) null else hit
    }

    /** Follows a short link's redirects, reading each hop for a position. Nothing is downloaded but headers. */
    private fun expand(link: String): GeoPoint? {
        var url = link.trim()
        repeat(MAX_REDIRECTS) {
            val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            try {
                connection.instanceFollowRedirects = false
                connection.requestMethod = "GET"
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Travelogue")
                val code = connection.responseCode
                if (code !in 300..399) return null
                val next = connection.getHeaderField("Location") ?: return null
                url = URL(URL(url), next).toString()
            } catch (e: Exception) {
                return null
            } finally {
                connection.disconnect()
            }
            // A consent page carries the real link inside its own, encoded.
            MapLinks.point(url)?.let { return it }
            runCatching { URLDecoder.decode(url, "UTF-8") }.getOrNull()?.let(MapLinks::point)?.let { return it }
        }
        return null
    }

    private suspend fun geocode(query: String): GeoPoint? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        val results: List<Address> = withTimeoutOrNull(TIMEOUT_MS.toLong() * 2) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocationName(query, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) { if (cont.isActive) cont.resume(addresses) }
                        override fun onError(errorMessage: String?) { if (cont.isActive) cont.resume(emptyList()) }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocationName(query, 1) }.getOrNull().orEmpty()
            }
        }.orEmpty()
        val a = results.firstOrNull() ?: return null
        if (!a.hasLatitude() || !a.hasLongitude()) return null
        return GeoPoint(a.latitude, a.longitude).takeUnless { it.latitude == 0.0 && it.longitude == 0.0 }
    }

    companion object {
        private const val TAG = "Travelogue"
        private const val TIMEOUT_MS = 6000
        private const val MAX_REDIRECTS = 5
        private const val MAX_KM_FROM_TRIP = 1500.0

        /**
         * What to ask the geocoder: the place's name with its address, or with the trip's destination
         * when no address was given, so "Tea Museum" is looked for in Munnar and not the world over.
         */
        fun geocodeQuery(name: String, address: String, tripDestination: String): String? {
            val n = name.trim()
            if (n.length < 3) return null
            val where = address.trim().ifEmpty { tripDestination.trim() }
            return if (where.isEmpty() || where.contains(n, ignoreCase = true)) where.ifEmpty { n } else "$n, $where"
        }
    }
}
