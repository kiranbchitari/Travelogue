package com.travelogue.app.domain

import com.travelogue.app.data.db.entity.PlaceEntity
import java.time.LocalDate
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A position on the map. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * One dot on a trip's route: a place, or several close enough together that their dots would overlap
 * (three sights in the same old town). [number] counts from 1 in the order they were visited.
 */
data class RouteStop(
    val number: Int,
    val places: List<PlaceEntity>,
    val point: GeoPoint,
    /** Distance from the stop before, 0 for the first: along [road] when there is one, else a straight line. */
    val kmFromPrevious: Double,
    /** The road taken from the stop before, once it has been looked up. Null draws a straight hop. */
    val road: List<GeoPoint>? = null,
) {
    val firstDate: LocalDate get() = places.first().visitDate!!
    val lastDate: LocalDate get() = places.last().visitDate!!
    /** "Fort Kochi Beach", with the others counted by the caller. */
    val name: String get() = places.first().name
    val extraPlaces: Int get() = places.size - 1
}

/** The road between two stops, and how far it is to drive. */
data class RoadLeg(val km: Double, val line: List<GeoPoint>)

/** Where a trip went: its visited places in order, joined into a route. Empty when nothing can be placed. */
data class TripRoute(val stops: List<RouteStop>) {
    val totalKm: Double get() = stops.sumOf { it.kmFromPrevious }
    val isEmpty: Boolean get() = stops.isEmpty()
    /** How many of the legs between stops follow a road. */
    val roadLegs: Int get() = stops.count { it.road != null }
    val legs: Int get() = (stops.size - 1).coerceAtLeast(0)

    /** This route with every leg that has a known road in [roads] (by [TripRoutes.legKey]) drawn and measured along it. */
    fun withRoads(roads: Map<String, RoadLeg>): TripRoute {
        if (roads.isEmpty() || stops.size < 2) return this
        var changed = false
        val out = stops.mapIndexed { i, stop ->
            val road = if (i == 0) null else roads[TripRoutes.legKey(stops[i - 1].point, stop.point)]
            if (road == null) stop else stop.copy(kmFromPrevious = road.km, road = road.line).also { changed = true }
        }
        return if (changed) TripRoute(out) else this
    }

    companion object {
        val Empty = TripRoute(emptyList())
    }
}

object TripRoutes {
    /** Places closer together than this always share a stop. */
    private const val MIN_MERGE_KM = 1.5
    /**
     * ...and so do places closer than this share of the whole route's spread. A dot on the map card is
     * about this wide once the route is fitted in, so anything nearer would sit on top of its neighbour.
     */
    private const val MERGE_SHARE = 0.10

    /**
     * The route through the places that were visited by [today] and have a position, in the order
     * they were visited. Neighbours in that order that sit close together become one stop; coming back
     * to an earlier area later in the trip makes a new stop, because the route did go back.
     */
    fun build(places: List<PlaceEntity>, today: LocalDate): TripRoute {
        val located = places
            .filter { it.visitDate != null && !it.visitDate.isAfter(today) && it.point != null }
            .sortedWith(compareBy({ it.visitDate }, { it.createdAt }, { it.id }))
        if (located.isEmpty()) return TripRoute.Empty

        val points = located.map { it.point!! }
        val spread = distanceKm(
            GeoPoint(points.minOf { it.latitude }, points.minOf { it.longitude }),
            GeoPoint(points.maxOf { it.latitude }, points.maxOf { it.longitude }),
        )
        val mergeKm = max(MIN_MERGE_KM, spread * MERGE_SHARE)

        val groups = mutableListOf<MutableList<PlaceEntity>>()
        located.forEach { place ->
            val current = groups.lastOrNull()
            if (current != null && distanceKm(current.first().point!!, place.point!!) <= mergeKm) current += place
            else groups += mutableListOf(place)
        }

        var previous: GeoPoint? = null
        val stops = groups.mapIndexed { i, group ->
            val point = group.first().point!!
            val km = previous?.let { distanceKm(it, point) } ?: 0.0
            previous = point
            RouteStop(number = i + 1, places = group, point = point, kmFromPrevious = km)
        }
        return TripRoute(stops)
    }

    /** Great-circle distance in kilometres. */
    fun distanceKm(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Names a leg by its two ends, to about a metre, so its road can be looked up and kept. */
    fun legKey(from: GeoPoint, to: GeoPoint): String =
        String.format(Locale.ENGLISH, "car:%.5f,%.5f;%.5f,%.5f", from.longitude, from.latitude, to.longitude, to.latitude)

    /**
     * The line drawn through the stops. A leg whose road is known follows it, joined to the two dots,
     * which may sit a little off the road. Any other leg is a gentle curve, bending the other way each
     * time, so a route that doubles back on itself doesn't draw one line on top of another.
     */
    fun line(stops: List<RouteStop>, pointsPerLeg: Int = 32): List<GeoPoint> {
        if (stops.size < 2) return stops.map { it.point }
        val line = mutableListOf(stops.first().point)
        stops.zipWithNext().forEachIndexed { i, (from, to) ->
            val a = from.point
            val b = to.point
            val road = to.road
            if (road != null) {
                line += road
                line += b
                return@forEachIndexed
            }
            val bend = if (i % 2 == 0) 0.13 else -0.13
            val dLat = b.latitude - a.latitude
            val dLon = b.longitude - a.longitude
            val cLat = (a.latitude + b.latitude) / 2 + dLon * bend
            val cLon = (a.longitude + b.longitude) / 2 - dLat * bend
            for (step in 1..pointsPerLeg) {
                val t = step.toDouble() / pointsPerLeg
                val u = 1 - t
                line += GeoPoint(
                    u * u * a.latitude + 2 * u * t * cLat + t * t * b.latitude,
                    u * u * a.longitude + 2 * u * t * cLon + t * t * b.longitude,
                )
            }
        }
        return line
    }
}

/** The place's position, when it has a usable one. (0, 0) is what a blank form once saved, not a place. */
val PlaceEntity.point: GeoPoint?
    get() {
        val lat = latitude ?: return null
        val lng = longitude ?: return null
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0 || (lat == 0.0 && lng == 0.0)) return null
        return GeoPoint(lat, lng)
    }
