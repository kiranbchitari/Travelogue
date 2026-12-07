package com.travelogue.app.data.location

import com.travelogue.app.domain.GeoPoint
import com.travelogue.app.domain.RouteStop
import com.travelogue.app.domain.TripRoute
import com.travelogue.app.domain.TripRoutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections

/** Looking up the road between two stops: what the server's answers mean, and what is kept on the phone. */
class RoadRoutesTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() = scope.cancel()

    private val belem = GeoPoint(38.6916, -9.2160)
    private val porto = GeoPoint(41.1469, -8.6148)
    private val newYork = GeoPoint(40.7128, -74.0060)
    private val road = listOf(GeoPoint(38.69193, -9.21475), GeoPoint(39.9, -8.9), GeoPoint(41.146823, -8.614566))

    private fun route(vararg points: GeoPoint) =
        TripRoute(points.mapIndexed { i, p -> RouteStop(i + 1, emptyList(), p, if (i == 0) 0.0 else TripRoutes.distanceKm(points[i - 1], p)) })

    private fun answer(line: List<GeoPoint>, metres: Double, ends: List<GeoPoint> = listOf(line.first(), line.last())) =
        """{"code":"Ok","routes":[{"geometry":"${encode(line).replace("\\", "\\\\")}","distance":$metres,"duration":1.0}],""" +
            """"waypoints":[${ends.joinToString(",") { """{"location":[${it.longitude},${it.latitude}],"name":""}""" }}]}"""

    private fun encode(points: List<GeoPoint>): String {
        val out = StringBuilder()
        var lastLat = 0L
        var lastLng = 0L
        fun put(value: Long) {
            var v = if (value < 0) (value shl 1).inv() else value shl 1
            while (v >= 0x20) { out.append(((0x20L or (v and 0x1f)) + 63).toInt().toChar()); v = v shr 5 }
            out.append((v + 63).toInt().toChar())
        }
        points.forEach {
            val lat = Math.round(it.latitude * 1e6)
            val lng = Math.round(it.longitude * 1e6)
            put(lat - lastLat); put(lng - lastLng)
            lastLat = lat; lastLng = lng
        }
        return out.toString()
    }

    private fun roads(online: Boolean = true, fetch: (String) -> String?) =
        RoadRoutes(folder.root, scope, isOnline = { online }, baseUrl = "https://roads.test/car/", userAgent = "test", fetch = { url, _ -> fetch(url) })

    private fun awaitLeg(r: RoadRoutes) = runBlocking { withTimeout(5000) { r.legs.first { it.isNotEmpty() } } }

    @Test fun `a good answer becomes the road and its length`() {
        val got = RoadRoutes.read(answer(road, 323_417.9), belem, porto) as RoadRoutes.Answer.Road
        assertEquals(323.4179, got.km, 1e-9)
        assertEquals(3, got.line.size)
        assertEquals(39.9, got.line[1].latitude, 1e-6)
    }

    @Test fun `no route is an answer, a broken reply is not`() {
        assertEquals(RoadRoutes.Answer.NoRoad, RoadRoutes.read("""{"code":"NoRoute","message":"Impossible route between points"}""", belem, porto))
        assertEquals(RoadRoutes.Answer.Failed, RoadRoutes.read("<html>502 Bad Gateway</html>", belem, porto))
        assertEquals(RoadRoutes.Answer.Failed, RoadRoutes.read("""{"code":"TooBig"}""", belem, porto))
        assertEquals(RoadRoutes.Answer.Failed, RoadRoutes.read("""{"code":"Ok","routes":[]}""", belem, porto))
    }

    @Test fun `a road that ends far from the stop is not its road`() {
        // Asked for Lisbon to New York, the server drives to the nearest road it can reach: still in Portugal.
        val wrong = answer(road, 35_339.5, ends = listOf(road.first(), GeoPoint(38.72, -9.47)))
        assertEquals(RoadRoutes.Answer.NoRoad, RoadRoutes.read(wrong, belem, newYork))
    }

    @Test fun `only believable roads are kept`() {
        assertTrue(RoadRoutes.plausible(straightKm = 278.0, roadKm = 323.0, offRoadKm = 0.1))
        // A lake shore or a hilltop a few kilometres from the road is still reached by it.
        assertTrue(RoadRoutes.plausible(straightKm = 45.0, roadKm = 60.0, offRoadKm = 4.0))
        assertFalse(RoadRoutes.plausible(straightKm = 45.0, roadKm = 60.0, offRoadKm = 9.0))
        // A drive round a whole sea, and a "road" shorter than the straight line.
        assertFalse(RoadRoutes.plausible(straightKm = 100.0, roadKm = 900.0, offRoadKm = 0.1))
        assertFalse(RoadRoutes.plausible(straightKm = 100.0, roadKm = 40.0, offRoadKm = 0.1))
    }

    @Test fun `a road is fetched once and then read from the phone`() {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val first = roads { asked += it; answer(road, 323_417.9) }
        first.load(route(belem, porto))
        val leg = awaitLeg(first).getValue(TripRoutes.legKey(belem, porto))
        assertEquals(323.4179, leg.km, 1e-9)
        assertEquals(listOf("https://roads.test/car/route/v1/driving/-9.21600,38.69160;-8.61480,41.14690?overview=full&geometries=polyline6"), asked.toList())

        // Another day, another start of the app, and no connection at all.
        val later = roads(online = false) { error("must not be asked again") }
        later.load(route(belem, porto))
        assertEquals(3, awaitLeg(later).getValue(TripRoutes.legKey(belem, porto)).line.size)
    }

    @Test fun `no road is remembered too, and a flight is never asked about`() {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val first = roads { asked += it; """{"code":"NoRoute"}""" }
        first.load(route(belem, porto, newYork))
        runBlocking { withTimeout(5000) { while (folder.root.listFiles().orEmpty().none { it.name.endsWith(".road") }) delay(20) } }
        runBlocking { delay(200) }
        assertEquals(1, asked.size)
        assertTrue(first.legs.value.isEmpty())

        val later = roads { error("must not be asked again") }
        later.load(route(belem, porto, newYork))
        runBlocking { delay(300) }
        assertTrue(later.legs.value.isEmpty())
    }

    @Test fun `offline or a failed lookup keeps nothing and asks again later`() {
        val offline = roads(online = false) { error("offline: must not be asked") }
        offline.load(route(belem, porto))
        runBlocking { delay(200) }
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())

        var calls = 0
        val flaky = roads { calls++; null }
        flaky.load(route(belem, porto))
        runBlocking { delay(300) }
        assertEquals(1, calls)
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
        // Straight after a failure it waits before trying the server again.
        flaky.load(route(belem, porto))
        runBlocking { delay(300) }
        assertEquals(1, calls)
    }
}
