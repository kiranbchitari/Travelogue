package com.travelogue.app.core.location

import java.util.Locale

/** What a lookup of "where am I" returns about an address. Any part may be missing. */
data class AddressParts(
    /** The building or spot itself: "Punnamada Jetty". Often just a house number, or a map code. */
    val feature: String? = null,
    val street: String? = null,
    val neighbourhood: String? = null,
    val town: String? = null,
    val state: String? = null,
    val country: String? = null,
    /** The whole address on one line, as it would be written on a letter. */
    val line: String? = null,
)

/** Turns an address lookup into the short lines the check-in sheet shows. */
object AddressText {
    // "8F6C+V3" and longer forms: a grid reference some lookups give in place of a name.
    private val mapCode = Regex("^[23456789CFGHJMPQRVWX]{4,8}\\+[23456789CFGHJMPQRVWX]{2,3}.*$")

    /** "Punnamada Jetty, Alappuzha": the most local name there is, then the town. Null when there is nothing to say. */
    fun headline(a: AddressParts): String? {
        val spot = listOf(a.feature?.takeIf(::isName), a.street?.takeIf(::isName), a.neighbourhood).firstNotNullOfOrNull { it.clean() }
        val town = a.town.clean()
        return when {
            spot != null && town != null && !spot.equals(town, ignoreCase = true) -> "$spot, $town"
            spot != null -> spot
            town != null -> town
            else -> a.state.clean() ?: a.country.clean()
        }
    }

    /** "Kerala, India", leaving out whatever the headline already says. */
    fun region(a: AddressParts): String? {
        val said = headline(a)
        return listOf(a.state.clean(), a.country.clean())
            .filterNotNull()
            .filterNot { it.equals(said, ignoreCase = true) }
            .distinct()
            .joinToString(", ")
            .ifEmpty { null }
    }

    /** What is saved as the place's address: the full line when there is one. */
    fun full(a: AddressParts): String = a.line.clean() ?: listOfNotNull(headline(a), region(a)).joinToString(", ")

    /** "9.49810, 76.33880", for when no address was found. */
    fun coordinates(latitude: Double, longitude: Double): String = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)

    /** A name has letters and is neither a map code nor the lookup's word for "nothing here". */
    private fun isName(s: String): Boolean {
        val t = s.trim()
        return t.any(Char::isLetter) && !mapCode.matches(t.uppercase()) && !t.equals("Unnamed Road", ignoreCase = true)
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
