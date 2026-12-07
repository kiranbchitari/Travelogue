package com.travelogue.app.core.location

import com.travelogue.app.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading a position out of the map links people paste. */
class MapLinksTest {
    @Test fun `a place link gives the pin not the view centre`() {
        val link = "https://www.google.com/maps/place/Fort+Kochi+Beach/@9.9641,76.2362,17z/data=!3m1!4b1!4m6!3m5!1s0x3b:0x1!8m2!3d9.9658!4d76.2421!16s"
        assertEquals(GeoPoint(9.9658, 76.2421), MapLinks.point(link))
    }

    @Test fun `a view link gives its centre`() {
        assertEquals(GeoPoint(38.6916, -9.216), MapLinks.point("https://www.google.com/maps/@38.6916,-9.2160,15z"))
    }

    @Test fun `query links are read`() {
        assertEquals(GeoPoint(9.5916, 76.394), MapLinks.point("https://maps.google.com/?q=9.5916,76.3940"))
        assertEquals(GeoPoint(9.5916, 76.394), MapLinks.point("https://www.google.com/maps/search/?api=1&query=9.5916%2C76.3940"))
        assertEquals(GeoPoint(-33.8568, 151.2153), MapLinks.point("https://maps.apple.com/?ll=-33.8568,151.2153&q=Opera"))
        assertEquals(GeoPoint(10.0753, 77.2208), MapLinks.point("https://maps.google.com/maps?q=loc:10.0753,77.2208"))
    }

    @Test fun `geo links are read`() {
        assertEquals(GeoPoint(35.0394, 135.7292), MapLinks.point("geo:35.0394,135.7292?z=16"))
        assertEquals(GeoPoint(35.0394, 135.7292), MapLinks.point("geo:0,0?q=35.0394,135.7292(Kinkaku-ji)"))
    }

    @Test fun `a link with only a name has no position`() {
        assertNull(MapLinks.point("https://maps.google.com/?q=Fort+Kochi+Beach"))
        assertNull(MapLinks.point("https://maps.app.goo.gl/AbCdEf123"))
        assertNull(MapLinks.point(""))
        assertNull(MapLinks.point("not a link"))
    }

    @Test fun `impossible coordinates are ignored`() {
        assertNull(MapLinks.point("https://www.google.com/maps/@123.5,76.2,15z"))
        assertNull(MapLinks.point("https://maps.google.com/?q=0,0"))
    }

    @Test fun `short links are recognised`() {
        assertTrue(MapLinks.isShort("https://maps.app.goo.gl/AbCdEf123"))
        assertTrue(MapLinks.isShort("https://goo.gl/maps/xyz"))
        assertFalse(MapLinks.isShort("https://www.google.com/maps/place/Kochi"))
        assertFalse(MapLinks.isShort("Fort Kochi"))
    }
}
