package com.travelogue.app.ui.map

import com.travelogue.app.domain.TripRoute
import java.util.Locale
import kotlin.math.roundToInt

/** The words that go with a route: how many stops, how far. */
object RouteText {
    fun stops(count: Int): String = if (count == 1) "1 stop" else "$count stops"

    /** A distance: "under 1 km", "4.5 km", "147 km", "1,240 km". */
    fun km(km: Double): String = when {
        km < 1.0 -> "under 1 km"
        km < 10.0 -> String.format(Locale.ENGLISH, "%.1f km", km).replace(".0 km", " km")
        else -> String.format(Locale.ENGLISH, "%,d km", km.roundToInt())
    }

    /** What the distances are measured along, so nobody takes a straight line for the drive. */
    fun note(route: TripRoute): String = when (route.roadLegs) {
        0 -> "Distances are straight lines between stops, not the roads taken."
        route.legs -> "Distances follow the roads between stops."
        else -> "Distances follow the roads where one was found. The other legs are straight lines."
    }

    /** "3 stops · 147 km". The distance is left out when there is nothing to measure. */
    fun summary(route: TripRoute): String =
        if (route.stops.size < 2 || route.totalKm < 1.0) stops(route.stops.size) else "${stops(route.stops.size)} · ${km(route.totalKm)}"
}
