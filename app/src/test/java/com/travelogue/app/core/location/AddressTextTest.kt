package com.travelogue.app.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The lines a check-in shows for where the phone is. */
class AddressTextTest {
    @Test fun `a named spot leads, followed by the town`() {
        val a = AddressParts(feature = "Punnamada Jetty", street = "Finishing Point Road", town = "Alappuzha", state = "Kerala", country = "India")
        assertEquals("Punnamada Jetty, Alappuzha", AddressText.headline(a))
        assertEquals("Kerala, India", AddressText.region(a))
    }

    @Test fun `a house number or a map code is not a name`() {
        assertEquals("MG Road, Kochi", AddressText.headline(AddressParts(feature = "42", street = "MG Road", town = "Kochi")))
        assertEquals("Kuttanad, Alappuzha", AddressText.headline(AddressParts(feature = "F9XM+2W", neighbourhood = "Kuttanad", town = "Alappuzha")))
        assertEquals("Munnar", AddressText.headline(AddressParts(feature = "Unnamed Road", street = "Unnamed Road", town = "Munnar")))
    }

    @Test fun `the town is not said twice`() {
        assertEquals("Alappuzha", AddressText.headline(AddressParts(feature = "Alappuzha", town = "Alappuzha")))
    }

    @Test fun `with little to go on it says what it can`() {
        assertEquals("Kerala", AddressText.headline(AddressParts(state = "Kerala", country = "India")))
        assertEquals("India", AddressText.region(AddressParts(state = "Kerala", country = "India")))
        assertNull(AddressText.headline(AddressParts()))
        assertNull(AddressText.region(AddressParts()))
    }

    @Test fun `the saved address is the full line when there is one`() {
        val line = "Punnamada, Finishing Point, Alappuzha, Kerala 688013, India"
        assertEquals(line, AddressText.full(AddressParts(feature = "Punnamada Jetty", town = "Alappuzha", line = " $line ")))
        assertEquals("Punnamada Jetty, Alappuzha, Kerala, India", AddressText.full(AddressParts(feature = "Punnamada Jetty", town = "Alappuzha", state = "Kerala", country = "India")))
        assertEquals("", AddressText.full(AddressParts()))
    }

    @Test fun `coordinates read the same in every language`() {
        assertEquals("9.49810, 76.33880", AddressText.coordinates(9.4981, 76.3388))
        assertEquals("-33.85680, 151.21530", AddressText.coordinates(-33.8568, 151.2153))
    }
}
