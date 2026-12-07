package com.travelogue.app.domain

import com.travelogue.app.data.db.entity.PlaceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The route drawn on a trip's map: which places make it, in what order, and how they are grouped. */
class TripRouteTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val aug1 = LocalDate.of(2026, 8, 1)
    private var nextId = 1L

    private fun place(name: String, lat: Double?, lng: Double?, visit: LocalDate? = aug1) =
        PlaceEntity(id = nextId, tripId = 1, name = name, latitude = lat, longitude = lng, visitDate = visit, createdAt = nextId++)

    private val fortKochi get() = place("Fort Kochi Beach", 9.9658, 76.2421, aug1)
    private val kashi get() = place("Kashi Art Café", 9.9677, 76.2425, aug1)
    private val palace get() = place("Mattancherry Palace", 9.9583, 76.2594, aug1.plusDays(1))
    private val lake get() = place("Vembanad Lake", 9.5916, 76.3940, aug1.plusDays(2))
    private val estate get() = place("Kolukkumalai Tea Estate", 10.0753, 77.2208, aug1.plusDays(4))

    @Test fun `places close together share one stop`() {
        val route = TripRoutes.build(listOf(fortKochi, kashi, palace, lake, estate), today)
        assertEquals(listOf(3, 1, 1), route.stops.map { it.places.size })
        assertEquals(listOf(1, 2, 3), route.stops.map { it.number })
        assertEquals("Fort Kochi Beach", route.stops[0].name)
        assertEquals(2, route.stops[0].extraPlaces)
    }

    @Test fun `stops follow the order of the visit not the order they were added`() {
        val route = TripRoutes.build(listOf(estate, lake, fortKochi), today)
        assertEquals(listOf("Fort Kochi Beach", "Vembanad Lake", "Kolukkumalai Tea Estate"), route.stops.map { it.name })
    }

    @Test fun `distances are measured stop to stop`() {
        val route = TripRoutes.build(listOf(fortKochi, lake, estate), today)
        assertEquals(0.0, route.stops[0].kmFromPrevious, 0.0)
        assertEquals(44.8, route.stops[1].kmFromPrevious, 1.5)
        assertEquals(105.0, route.stops[2].kmFromPrevious, 3.0)
        assertEquals(route.stops.sumOf { it.kmFromPrevious }, route.totalKm, 0.0001)
    }

    @Test fun `a place with no position or no visit is left off the map`() {
        val route = TripRoutes.build(
            listOf(fortKochi, place("No position", null, null), place("Not visited", 9.6, 76.4, visit = null), place("Next week", 9.7, 76.5, visit = today.plusDays(7))),
            today,
        )
        assertEquals(listOf("Fort Kochi Beach"), route.stops.map { it.name })
    }

    @Test fun `zero zero is not a position`() {
        assertNull(place("Blank", 0.0, 0.0).point)
        assertTrue(TripRoutes.build(listOf(place("Blank", 0.0, 0.0)), today).isEmpty)
    }

    @Test fun `no places gives an empty route`() {
        assertTrue(TripRoutes.build(emptyList(), today).isEmpty)
        assertEquals(0.0, TripRoute.Empty.totalKm, 0.0)
    }

    @Test fun `a city trip keeps its sights apart`() {
        // Everything within a few kilometres: only truly neighbouring sights merge.
        val a = place("Belém Tower", 38.6916, -9.2160, aug1)
        val b = place("Jerónimos Monastery", 38.6979, -9.2068, aug1)
        val c = place("Alfama", 38.7120, -9.1300, aug1.plusDays(1))
        val d = place("Parque das Nações", 38.7680, -9.0940, aug1.plusDays(2))
        assertEquals(listOf(2, 1, 1), TripRoutes.build(listOf(a, b, c, d), today).stops.map { it.places.size })
    }

    @Test fun `on a long route places a short drive apart share a stop`() {
        // Belém and Sintra are 17 km apart; next to a 290 km trip to Porto their dots would overlap.
        val belem = place("Belém Tower", 38.6916, -9.2160, aug1)
        val pena = place("Pena Palace", 38.7876, -9.3906, aug1.plusDays(1))
        val lello = place("Livraria Lello", 41.1469, -8.6148, aug1.plusDays(3))
        val route = TripRoutes.build(listOf(belem, pena, lello), today)
        assertEquals(listOf(2, 1), route.stops.map { it.places.size })
    }

    @Test fun `going back to an earlier area makes a new stop`() {
        val back = place("Kochi airport hotel", 9.9660, 76.2430, aug1.plusDays(5))
        val route = TripRoutes.build(listOf(fortKochi, lake, back), today)
        assertEquals(3, route.stops.size)
    }

    @Test fun `the drawn line starts and ends on the stops`() {
        val route = TripRoutes.build(listOf(fortKochi, lake, estate), today)
        val line = TripRoutes.line(route.stops, pointsPerLeg = 8)
        assertEquals(1 + 2 * 8, line.size)
        assertEquals(route.stops.first().point, line.first())
        assertEquals(route.stops.last().point.latitude, line.last().latitude, 1e-9)
        assertEquals(route.stops.last().point.longitude, line.last().longitude, 1e-9)
        assertEquals(route.stops[1].point.latitude, line[8].latitude, 1e-9)
    }

    @Test fun `a leg with a known road is drawn and measured along it`() {
        val route = TripRoutes.build(listOf(fortKochi, lake, estate), today)
        val straight = route.stops[1].kmFromPrevious
        val bend = GeoPoint(9.80, 76.36)
        val road = RoadLeg(km = 52.0, line = listOf(GeoPoint(9.9650, 76.2430), bend, GeoPoint(9.5920, 76.3930)))
        val withRoad = route.withRoads(mapOf(TripRoutes.legKey(route.stops[0].point, route.stops[1].point) to road))

        assertEquals(52.0, withRoad.stops[1].kmFromPrevious, 0.0)
        assertEquals(1, withRoad.roadLegs)
        assertEquals(2, withRoad.legs)
        assertEquals(route.totalKm - straight + 52.0, withRoad.totalKm, 1e-9)

        val line = TripRoutes.line(withRoad.stops, pointsPerLeg = 8)
        // The first dot, the road, the second dot, then the curve of the leg that has no road.
        assertEquals(1 + 3 + 1 + 8, line.size)
        assertEquals(route.stops[0].point, line.first())
        assertEquals(bend, line[2])
        assertEquals(route.stops[1].point, line[4])
    }

    @Test fun `a road for some other leg changes nothing`() {
        val route = TripRoutes.build(listOf(fortKochi, lake, estate), today)
        val elsewhere = RoadLeg(10.0, listOf(GeoPoint(1.0, 1.0), GeoPoint(1.1, 1.1)))
        // The same two stops the other way round are a different leg.
        val back = TripRoutes.legKey(route.stops[1].point, route.stops[0].point)
        assertTrue(route.withRoads(mapOf(back to elsewhere)) === route)
        assertEquals(0, route.roadLegs)
    }

    @Test fun `one stop has no line`() {
        val route = TripRoutes.build(listOf(fortKochi), today)
        assertEquals(1, TripRoutes.line(route.stops).size)
    }
}
