package com.travelogue.app.ui.memories

import com.travelogue.app.data.db.entity.PlaceEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Hotel stays and bookings join the trip's story on their day, not before. */
class StoryHappenedTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val tripStart = LocalDate.of(2026, 12, 31)

    @Test fun `something in the past has happened`() {
        assertTrue(hasHappened(LocalDate.of(2026, 8, 3), today, tripStart))
    }

    @Test fun `something today has happened`() {
        assertTrue(hasHappened(today, today, tripStart))
    }

    @Test fun `something tomorrow or later has not`() {
        assertFalse(hasHappened(today.plusDays(1), today, tripStart))
        assertFalse(hasHappened(LocalDate.of(2026, 12, 30), today, tripStart))
    }

    @Test fun `an undated booking waits for the trip to begin`() {
        assertFalse(hasHappened(null, today, tripStart))
        assertTrue(hasHappened(null, tripStart, tripStart))
        assertTrue(hasHappened(null, today, LocalDate.of(2026, 8, 1)))
    }

    private fun place(visit: LocalDate?) = PlaceEntity(tripId = 1, name = "Kinkaku-ji", visitDate = visit)

    @Test fun `a place visited today or earlier is in the story`() {
        assertTrue(place(today).visitedBy(today))
        assertTrue(place(LocalDate.of(2026, 8, 3)).visitedBy(today))
    }

    @Test fun `a place planned for a later day is not visited yet`() {
        assertFalse(place(today.plusDays(1)).visitedBy(today))
    }

    @Test fun `a place with no visit date is still to see`() {
        assertFalse(place(null).visitedBy(today))
    }
}
