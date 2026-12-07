package com.travelogue.app.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolylineTest {
    @Test fun `the textbook line decodes to its three points`() {
        val points = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 5)
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].latitude, 1e-9)
        assertEquals(-120.2, points[0].longitude, 1e-9)
        assertEquals(40.7, points[1].latitude, 1e-9)
        assertEquals(-120.95, points[1].longitude, 1e-9)
        assertEquals(43.252, points[2].latitude, 1e-9)
        assertEquals(-126.453, points[2].longitude, 1e-9)
    }

    @Test fun `nothing decodes to nothing`() {
        assertTrue(Polyline.decode("").isEmpty())
    }

    @Test fun `a line cut short or made of other text is refused whole`() {
        assertTrue(Polyline.decode("_p~iF~ps|U_ulL", precision = 5).isEmpty())
        assertTrue(Polyline.decode("not a line\n").isEmpty())
        // Read at the wrong precision the numbers leave the globe.
        assertTrue(Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 3).isEmpty())
    }
}
