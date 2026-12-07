package com.travelogue.app.data.location

import android.util.Log
import com.travelogue.app.core.location.Polyline
import com.travelogue.app.domain.GeoPoint
import com.travelogue.app.domain.RoadLeg
import com.travelogue.app.domain.TripRoute
import com.travelogue.app.domain.TripRoutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Finds the road between two stops of a trip's route, so the map can draw the way that was driven
 * and not a straight hop. The roads come from the OpenStreetMap community's free routing server
 * (OSRM, run by FOSSGIS): no key, but it asks for light use, so each leg is asked for once, one
 * request a second at most, and then kept on the phone for good.
 *
 * A leg with no sensible road (across the sea, or too far to have been driven) is remembered as
 * such and stays a straight hop. When the phone is offline or the server is down the leg is simply
 * left as it is and asked for again later.
 */
class RoadRoutes(
    private val dir: File,
    private val scope: CoroutineScope,
    private val isOnline: () -> Boolean,
    private val baseUrl: String,
    private val userAgent: String,
    private val fetch: (url: String, userAgent: String) -> String? = ::httpGet,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val found = MutableStateFlow<Map<String, RoadLeg>>(emptyMap())
    /** Every road known so far, by [TripRoutes.legKey]. Grows as legs are read from the phone or fetched. */
    val legs: StateFlow<Map<String, RoadLeg>> = found

    private val lock = Mutex()
    /** Legs that need no more work this session: their road is known, or known not to exist. */
    private val settled: MutableSet<String> = Collections.synchronizedSet(HashSet())
    /** Legs whose lookup failed, and when to try them again. */
    private val retryAt = ConcurrentHashMap<String, Long>()
    private var lastRequestAt = 0L

    /** Looks up the road of every leg of [route] that isn't known yet. Returns at once; work goes on behind. */
    fun load(route: TripRoute) {
        val wanted = route.stops.zipWithNext { a, b -> a.point to b.point }.filter { (a, b) -> TripRoutes.legKey(a, b) !in settled }
        if (wanted.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                wanted.forEach { (a, b) ->
                    runCatching { resolve(a, b) }.onFailure { Log.w(TAG, "road lookup failed", it) }
                }
            }
        }
    }

    private suspend fun resolve(from: GeoPoint, to: GeoPoint) {
        val key = TripRoutes.legKey(from, to)
        if (key in settled) return
        val file = File(dir, fileName(key))
        if (file.exists()) {
            val saved = runCatching { parseSaved(file.readText()) }.getOrNull()
            if (saved != null) {
                if (saved is Saved.Road) found.update { it + (key to saved.leg) }
                settled += key
                return
            }
            file.delete() // unreadable: fetch it again
        }
        if (TripRoutes.distanceKm(from, to) > MAX_DRIVEN_KM) {
            settled += key
            return
        }
        if (!isOnline() || now() < (retryAt[key] ?: 0L)) return

        val wait = lastRequestAt + MIN_GAP_MS - now()
        if (wait > 0) delay(wait)
        lastRequestAt = now()
        val body = fetch(url(from, to), userAgent)
        when (val answer = body?.let { read(it, from, to) } ?: Answer.Failed) {
            is Answer.Road -> {
                save(file, "$FORMAT\n${answer.km}\n${answer.encoded}")
                found.update { it + (key to RoadLeg(answer.km, answer.line)) }
                settled += key
            }
            Answer.NoRoad -> {
                save(file, "$FORMAT\n$NONE")
                settled += key
            }
            Answer.Failed -> retryAt[key] = now() + RETRY_AFTER_MS
        }
    }

    private fun url(from: GeoPoint, to: GeoPoint): String =
        "${baseUrl.trimEnd('/')}/route/v1/driving/${coordinate(from)};${coordinate(to)}?overview=full&geometries=polyline6"

    private fun save(file: File, text: String) {
        runCatching {
            dir.mkdirs()
            val temp = File(dir, file.name + ".tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) temp.delete()
        }
    }

    internal sealed interface Answer {
        data class Road(val km: Double, val encoded: String, val line: List<GeoPoint>) : Answer
        /** The server answered, and there is no road worth drawing. */
        data object NoRoad : Answer
        /** No usable answer; worth asking again later. */
        data object Failed : Answer
    }

    private sealed interface Saved {
        data class Road(val leg: RoadLeg) : Saved
        data object None : Saved
    }

    private fun parseSaved(text: String): Saved? {
        val lines = text.split('\n')
        if (lines.firstOrNull() != FORMAT) return null
        if (lines.getOrNull(1) == NONE) return Saved.None
        val km = lines.getOrNull(1)?.toDoubleOrNull() ?: return null
        val line = Polyline.decode(lines.getOrNull(2).orEmpty())
        return if (line.size < 2) null else Saved.Road(RoadLeg(km, line))
    }

    companion object {
        private const val TAG = "Travelogue"
        private const val FORMAT = "road-1"
        private const val NONE = "none"
        private const val TIMEOUT_MS = 12_000
        /** The server's rule is one request a second. */
        private const val MIN_GAP_MS = 1_100L
        private const val RETRY_AFTER_MS = 5 * 60_000L
        /** Stops further apart than this were flown between, not driven. */
        const val MAX_DRIVEN_KM = 1500.0
        /** A stop may sit this far from the nearest road (a lake, a peak) and still be reached by it. */
        private const val MAX_OFF_ROAD_KM = 5.0
        private const val MAX_OFF_ROAD_SHARE = 0.10

        private val json = Json { ignoreUnknownKeys = true }

        private fun coordinate(p: GeoPoint) = String.format(Locale.ENGLISH, "%.5f,%.5f", p.longitude, p.latitude)

        private fun fileName(key: String): String =
            MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString("") { "%02x".format(it) } + ".road"

        /** Makes sense of the routing server's answer for the leg [from] → [to]. */
        internal fun read(body: String, from: GeoPoint, to: GeoPoint): Answer {
            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return Answer.Failed
            when (root["code"]?.jsonPrimitive?.contentOrNull) {
                "Ok" -> Unit
                "NoRoute", "NoSegment" -> return Answer.NoRoad
                else -> return Answer.Failed
            }
            return runCatching {
                val route = root.getValue("routes").jsonArray.first().jsonObject
                val km = route.getValue("distance").jsonPrimitive.doubleOrNull!! / 1000.0
                val encoded = route.getValue("geometry").jsonPrimitive.content
                val line = Polyline.decode(encoded)
                // Where the server put each end on a road: [longitude, latitude].
                val ends = root["waypoints"]?.jsonArray.orEmpty().mapNotNull { w ->
                    val at = w.jsonObject["location"]?.jsonArray ?: return@mapNotNull null
                    GeoPoint(at[1].jsonPrimitive.doubleOrNull!!, at[0].jsonPrimitive.doubleOrNull!!)
                }
                val offRoad = if (ends.size == 2) max(TripRoutes.distanceKm(from, ends[0]), TripRoutes.distanceKm(to, ends[1])) else 0.0
                if (line.size >= 2 && plausible(TripRoutes.distanceKm(from, to), km, offRoad)) Answer.Road(km, encoded, line) else Answer.NoRoad
            }.getOrDefault(Answer.Failed)
        }

        /**
         * Whether a road of [roadKm] is a believable way between two stops [straightKm] apart. A stop
         * far from any road was moved a long way to reach one, so the "road" goes somewhere else; a road
         * many times the straight distance is a detour round a sea nobody drove.
         */
        internal fun plausible(straightKm: Double, roadKm: Double, offRoadKm: Double): Boolean =
            offRoadKm <= max(MAX_OFF_ROAD_KM, straightKm * MAX_OFF_ROAD_SHARE) &&
                roadKm >= straightKm * 0.7 &&
                roadKm <= straightKm * 4 + 20

        /** The body of a plain GET: the route, or the server's "no route" answer. Null when it didn't answer properly. */
        private fun httpGet(url: String, userAgent: String): String? {
            val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            return try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", "application/json")
                when (connection.responseCode) {
                    200 -> connection.inputStream.bufferedReader().use { it.readText() }
                    400 -> connection.errorStream?.bufferedReader()?.use { it.readText() }
                    else -> null
                }
            } catch (e: Exception) {
                null
            } finally {
                connection.disconnect()
            }
        }
    }
}
