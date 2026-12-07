package com.travelogue.app.data.tripmode

import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.settings.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Which trip the app is narrowed to, and which trips Home has already asked about. */
class TripModeTest {
    private val start = LocalDate.of(2026, 8, 1)
    private fun trip(id: Long, uuid: String) = TripEntity(id = id, uuid = uuid, name = "Trip $id", destination = "X", startDate = start, endDate = start.plusDays(3))

    @Test fun `trip mode is on for the remembered trip`() {
        assertEquals(TripModeState.On(2), TripMode.stateFor("b", listOf(trip(1, "a"), trip(2, "b"))))
    }

    @Test fun `the full app shows when no trip is remembered or it is gone`() {
        assertEquals(TripModeState.Off, TripMode.stateFor(null, listOf(trip(1, "a"))))
        assertEquals(TripModeState.Off, TripMode.stateFor("b", listOf(trip(1, "a"))))
        assertEquals(TripModeState.Off, TripMode.stateFor("b", emptyList()))
    }

    @Test fun `leaving settles the offer only while the trip is underway`() {
        val t = trip(1, "a")
        assertFalse(TripMode.underway(t, start.minusDays(1)))
        assertTrue(TripMode.underway(t, start))
        assertTrue(TripMode.underway(t, start.plusDays(3)))
        assertFalse(TripMode.underway(t, start.plusDays(4)))
    }

    @Test fun `answered offers survive being saved and read back`() {
        val saved = SettingsRepository.encodeDeclined(linkedSetOf("a", "b", "c"))
        assertEquals(setOf("a", "b", "c"), SettingsRepository.decodeDeclined(saved))
        assertEquals(emptySet<String>(), SettingsRepository.decodeDeclined(null))
        assertEquals(emptySet<String>(), SettingsRepository.decodeDeclined(""))
    }

    @Test fun `only the most recent answers are kept`() {
        val many = (1..80).map { "t$it" }.toCollection(LinkedHashSet())
        val kept = SettingsRepository.decodeDeclined(SettingsRepository.encodeDeclined(many))
        assertEquals(60, kept.size)
        assertEquals("t21", kept.first())
        assertEquals("t80", kept.last())
    }
}
