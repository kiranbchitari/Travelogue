package com.travelogue.app.data.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What is asked of the geocoder for a place saved without coordinates. */
class GeocodeQueryTest {
    @Test fun `the address narrows the name down`() {
        assertEquals("Kashi Art Café, Burgher Street, Fort Kochi", PlaceLocator.geocodeQuery("Kashi Art Café", "Burgher Street, Fort Kochi", "Kochi & Alleppey"))
    }

    @Test fun `with no address the trip's destination is used`() {
        assertEquals("Tea Museum, Munnar, India", PlaceLocator.geocodeQuery(" Tea Museum ", "", "Munnar, India"))
    }

    @Test fun `an address that already names the place is used as it is`() {
        assertEquals("Pena Palace, Sintra", PlaceLocator.geocodeQuery("Pena Palace", "Pena Palace, Sintra", "Lisbon"))
    }

    @Test fun `a name alone is still tried`() {
        assertEquals("Kinkaku-ji", PlaceLocator.geocodeQuery("Kinkaku-ji", "", ""))
    }

    @Test fun `a name too short to mean anything is not looked up`() {
        assertNull(PlaceLocator.geocodeQuery("AB", "", "Kyoto"))
    }
}
