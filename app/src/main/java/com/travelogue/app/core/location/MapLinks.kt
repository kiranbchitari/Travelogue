package com.travelogue.app.core.location

import com.travelogue.app.domain.GeoPoint

/**
 * Reads the position out of a map link, so nobody has to type coordinates. Understands the links
 * Google Maps and other map apps share: the pin (`!3d..!4d..`), a `q=`, `ll=` or `query=` pair,
 * the view centre (`@lat,lng`) and `geo:` links. Short links (maps.app.goo.gl) carry no position
 * themselves; they have to be opened first to find the long link behind them.
 */
object MapLinks {
    private const val NUM = """(-?\d{1,3}(?:\.\d+)?)"""
    private val pin = Regex("""!3d$NUM!4d$NUM""")
    private val pair = Regex("""[?&](?:q|ll|sll|query|destination|daddr|center|loc)=(?:loc:)?$NUM(?:,|%2C)\s*$NUM""", RegexOption.IGNORE_CASE)
    private val centre = Regex("""@$NUM,$NUM""")
    private val geo = Regex("""^geo:$NUM,$NUM""", RegexOption.IGNORE_CASE)
    private val geoQuery = Regex("""^geo:[^?]*\?q=$NUM,$NUM""", RegexOption.IGNORE_CASE)

    /** The position a link points at, or null when it has none. The pin wins over the view's centre. */
    fun point(link: String): GeoPoint? {
        val url = link.trim()
        if (url.isEmpty()) return null
        val candidates = sequenceOf(pin, geoQuery, pair, geo, centre).mapNotNull { it.find(url) }
        return candidates.firstNotNullOfOrNull { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lng = m.groupValues[2].toDoubleOrNull()
            if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0 || (lat == 0.0 && lng == 0.0)) null
            else GeoPoint(lat, lng)
        }
    }

    /** Whether the link is a short one that only redirects to the real link. */
    fun isShort(link: String): Boolean {
        val host = Regex("""^https?://([^/?#]+)""", RegexOption.IGNORE_CASE).find(link.trim())?.groupValues?.get(1)?.lowercase() ?: return false
        return host == "maps.app.goo.gl" || host == "goo.gl" || host == "g.co" || host == "g.page" || host.endsWith(".app.goo.gl")
    }
}
