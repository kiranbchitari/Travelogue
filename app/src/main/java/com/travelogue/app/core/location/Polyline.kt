package com.travelogue.app.core.location

import com.travelogue.app.domain.GeoPoint

/** Reads the compact text form routing services send a line in ("encoded polyline", six decimals). */
object Polyline {
    /** The points of [encoded], or an empty list when it is cut short or not a polyline at all. */
    fun decode(encoded: String, precision: Int = 6): List<GeoPoint> {
        var factor = 1.0
        repeat(precision) { factor *= 10 }
        val points = ArrayList<GeoPoint>(encoded.length / 4)
        var index = 0
        var lat = 0L
        var lng = 0L
        while (index < encoded.length) {
            val dLat = next(encoded, index) ?: return emptyList()
            index = dLat.second
            val dLng = next(encoded, index) ?: return emptyList()
            index = dLng.second
            lat += dLat.first
            lng += dLng.first
            val point = GeoPoint(lat / factor, lng / factor)
            if (point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0) return emptyList()
            points += point
        }
        return points
    }

    /** One signed number starting at [start], and where the next one begins. */
    private fun next(text: String, start: Int): Pair<Long, Int>? {
        var index = start
        var shift = 0
        var result = 0L
        while (true) {
            if (index >= text.length || shift > 60) return null
            val chunk = text[index++].code - 63
            if (chunk !in 0..63) return null
            result = result or ((chunk and 0x1f).toLong() shl shift)
            shift += 5
            if (chunk < 0x20) break
        }
        val value = if (result and 1L == 1L) (result shr 1).inv() else result shr 1
        return value to index
    }
}
