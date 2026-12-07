package com.travelogue.app.ui.map

import com.travelogue.app.data.db.entity.PlaceEntity
import com.travelogue.app.domain.TripRoute
import com.travelogue.app.domain.TripRoutes
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RouteTextTest {
    private val day = LocalDate.of(2026, 8, 1)
    private fun place(id: Long, lat: Double, lng: Double) =
        PlaceEntity(id = id, tripId = 1, name = "Place $id", latitude = lat, longitude = lng, visitDate = day.plusDays(id), createdAt = id)

    @Test fun `stops are counted in words`() {
        assertEquals("1 stop", RouteText.stops(1))
        assertEquals("3 stops", RouteText.stops(3))
    }

    @Test fun `distances read naturally`() {
        assertEquals("under 1 km", RouteText.km(0.4))
        assertEquals("4.5 km", RouteText.km(4.5))
        assertEquals("7 km", RouteText.km(7.0))
        assertEquals("147 km", RouteText.km(147.2))
        assertEquals("1,240 km", RouteText.km(1240.4))
    }

    @Test fun `a route is summed up with its distance`() {
        val route = TripRoutes.build(listOf(place(1, 9.9658, 76.2421), place(2, 9.5916, 76.3940), place(3, 10.0753, 77.2208)), day.plusDays(30))
        assertEquals("3 stops · ${RouteText.km(route.totalKm)}", RouteText.summary(route))
    }

    @Test fun `one stop has no distance`() {
        val route = TripRoutes.build(listOf(place(1, 9.9658, 76.2421)), day.plusDays(30))
        assertEquals("1 stop", RouteText.summary(route))
        assertEquals("0 stops", RouteText.summary(TripRoute.Empty))
    }

    @Test fun `a shared dot is named after its first place`() {
        val route = TripRoutes.build(listOf(place(1, 9.9658, 76.2421), place(2, 9.9677, 76.2425), place(3, 10.0753, 77.2208)), day.plusDays(30))
        assertEquals("Place 1 +1", stopLabel(route.stops[0]))
        assertEquals("Place 3", stopLabel(route.stops[1]))
    }
}
