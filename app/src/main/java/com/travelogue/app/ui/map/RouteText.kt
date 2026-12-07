package com.travelogue.app.ui.map

import com.travelogue.app.domain.TripRoute
import java.util.Locale
import kotlin.math.roundToInt

/** The words that go with a route: how many stops, how far. */
object RouteText {
    fun stops(count: Int): String = if (count == 1) "1 stop" else "$count stops"

    /** A straight-line distance: "under 1 km", "4.5 km", "147 km", "1,240 km". */
    fun km(km: Double): String = when {
        km < 1.0 -> "under 1 km"
        km < 10.0 -> String.format(Locale.ENGLISH, "%.1f km", km).replace(".0 km", " km")
        else -> String.format(Locale.ENGLISH, "%,d km", km.roundToInt())
    }

    /** "3 stops · 147 km". The distance is left out when there is nothing to measure. */
    fun summary(route: TripRoute): String =
        if (route.stops.size < 2 || route.totalKm < 1.0) stops(route.stops.size) else "${stops(route.stops.size)} · ${km(route.totalKm)}"
}
