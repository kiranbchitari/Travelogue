package com.travelogue.app.ui.home

import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HomeStoryTest {

    private val today = LocalDate.of(2026, 12, 7)

    private fun trip(id: Long, start: LocalDate, end: LocalDate, destination: String = "Goa", archived: Boolean = false) =
        TripEntity(id = id, uuid = "t$id", name = "Trip $id", destination = destination, startDate = start, endDate = end, archived = archived)

    private fun photo(id: Long, tripId: Long, on: LocalDate, favourite: Boolean = false) =
        TripPhotoEntity(id = id, tripId = tripId, relativePath = "p$id.jpg", takenAt = on.atTime(10, 0), isFavourite = favourite)

    private fun spotlight(
        trips: List<TripEntity>,
        places: Map<Long, Int> = emptyMap(),
        memories: Map<Long, Int> = emptyMap(),
        viewerOf: Set<Long> = emptySet(),
    ) = HomeStory.spotlight(trips, today, { places[it] ?: 0 }, { memories[it] ?: 0 }, { it !in viewerOf })

    private val past = trip(1, today.minusDays(40), today.minusDays(35), "Kyoto")
    private val older = trip(2, today.minusDays(400), today.minusDays(390), "Lisbon")
    private val ongoing = trip(3, today.minusDays(2), today.plusDays(2), "Hampi")
    private val soon = trip(4, today.plusDays(13), today.plusDays(17), "Goa")
    private val later = trip(5, today.plusDays(90), today.plusDays(95), "Leh")

    // Which trip leads ---------------------------------------------------------------------------

    @Test fun `a trip that is happening leads over everything else`() {
        val s = spotlight(listOf(past, soon, ongoing, later))!!
        assertEquals(ongoing.id, s.trip.id)
        assertEquals(Moment.NOW, s.moment)
        assertEquals(3, s.dayNumber)
        assertEquals(NextStep.ADD_TODAYS_PHOTOS, s.step)
    }

    @Test fun `with nothing happening the nearest upcoming trip leads`() {
        val s = spotlight(listOf(past, later, soon))!!
        assertEquals(soon.id, s.trip.id)
        assertEquals(Moment.NEXT, s.moment)
        assertEquals(13, s.daysAway)
    }

    @Test fun `with nothing ahead the most recently finished trip leads`() {
        val s = spotlight(listOf(older, past))!!
        assertEquals(past.id, s.trip.id)
        assertEquals(Moment.LAST, s.moment)
    }

    @Test fun `archived trips never lead and no trips means no spotlight`() {
        assertNull(spotlight(emptyList()))
        assertNull(spotlight(listOf(soon.copy(archived = true))))
        assertEquals(past.id, spotlight(listOf(soon.copy(archived = true), past))!!.trip.id)
    }

    // The one next step --------------------------------------------------------------------------

    @Test fun `an upcoming trip with no places asks for the first one, then shows the plan`() {
        assertEquals(NextStep.ADD_FIRST_PLACE, spotlight(listOf(soon))!!.step)
        assertEquals(NextStep.SEE_PLAN, spotlight(listOf(soon), places = mapOf(soon.id to 4))!!.step)
    }

    @Test fun `a finished trip is relived when it has memories, else asks for photos`() {
        assertEquals(NextStep.RELIVE, spotlight(listOf(past), memories = mapOf(past.id to 3))!!.step)
        assertEquals(NextStep.ADD_PHOTOS, spotlight(listOf(past))!!.step)
    }

    @Test fun `someone who can only view a trip is never asked to add to it`() {
        assertEquals(NextStep.OPEN, spotlight(listOf(ongoing), viewerOf = setOf(ongoing.id))!!.step)
        assertEquals(NextStep.SEE_PLAN, spotlight(listOf(soon), viewerOf = setOf(soon.id))!!.step)
        assertEquals(NextStep.OPEN, spotlight(listOf(past), viewerOf = setOf(past.id))!!.step)
    }

    // The words ----------------------------------------------------------------------------------

    @Test fun `the line under the greeting says what today means`() {
        assertEquals("Where shall we go first?", HomeStory.line(null, hasTrips = false))
        assertEquals("Where to next?", HomeStory.line(null, hasTrips = true))
        assertEquals("You're in Hampi. Day 3 of 5.", HomeStory.line(spotlight(listOf(ongoing)), true))
        assertEquals("You're in Hampi today.", HomeStory.line(spotlight(listOf(trip(9, today, today, "Hampi"))), true))
        assertEquals("13 days until Goa.", HomeStory.line(spotlight(listOf(soon)), true))
        assertEquals("Only 3 days until Goa.", HomeStory.line(spotlight(listOf(trip(9, today.plusDays(3), today.plusDays(5)))), true))
        assertEquals("Goa is tomorrow.", HomeStory.line(spotlight(listOf(trip(9, today.plusDays(1), today.plusDays(5)))), true))
        assertEquals("Leh is on the horizon.", HomeStory.line(spotlight(listOf(later)), true))
        assertEquals("Remember Kyoto?", HomeStory.line(spotlight(listOf(past)), true))
    }

    @Test fun `a trip with no destination is called by its name`() {
        assertEquals("Remember Trip 1?", HomeStory.line(spotlight(listOf(past.copy(destination = ""))), true))
    }

    @Test fun `the card's tag`() {
        assertEquals("Happening now", HomeStory.tag(spotlight(listOf(ongoing))!!))
        assertEquals("In 13 days", HomeStory.tag(spotlight(listOf(soon))!!))
        assertEquals("Tomorrow", HomeStory.tag(spotlight(listOf(trip(9, today.plusDays(1), today.plusDays(5))))!!))
        assertEquals("Coming up", HomeStory.tag(spotlight(listOf(later))!!))
        assertEquals("Your last trip", HomeStory.tag(spotlight(listOf(past))!!))
    }

    // The memory ---------------------------------------------------------------------------------

    @Test fun `a photo taken on this date in an earlier year wins, favourites first`() {
        val photos = listOf(
            photo(1, past.id, today.minusDays(38)),
            photo(2, older.id, today.minusYears(2)),
            photo(3, older.id, today.minusYears(1), favourite = true),
        )
        val m = HomeStory.memory(photos, listOf(past, older), today)!!
        assertEquals(3L, m.photo.id)
        assertEquals(1, m.yearsAgo)
        assertEquals(older.id, m.trip.id)
    }

    @Test fun `otherwise the photo is the same all day and changes the next day`() {
        val photos = (1L..5L).map { photo(it, past.id, today.minusDays(40 - it)) }
        val a = HomeStory.memory(photos, listOf(past), today)!!
        assertEquals(a, HomeStory.memory(photos.reversed(), listOf(past), today))
        assertEquals(0, a.yearsAgo)
        assertNotEquals(a.photo.id, HomeStory.memory(photos, listOf(past), today.plusDays(1))!!.photo.id)
    }

    @Test fun `every photo gets its turn over time`() {
        val photos = (1L..5L).map { photo(it, older.id, today.minusDays(395)) }
        val seen = (0L..9L).map { HomeStory.memory(photos, listOf(older), today.plusDays(it))!!.photo.id }.toSet()
        assertEquals(photos.map { it.id }.toSet(), seen)
    }

    @Test fun `favourites come up every other day`() {
        val photos = (1L..6L).map { photo(it, older.id, today.minusDays(395), favourite = it == 4L) }
        val picks = (0L..1L).map { HomeStory.memory(photos, listOf(older), today.plusDays(it))!!.photo.id }
        assertTrue(4L in picks)
    }

    @Test fun `photos dated ahead are only used when there is nothing else`() {
        val ahead = photo(1, soon.id, soon.startDate)
        val before = photo(2, past.id, today.minusDays(38))
        assertEquals(2L, HomeStory.memory(listOf(ahead, before), listOf(soon, past), today)!!.photo.id)
        assertEquals(1L, HomeStory.memory(listOf(ahead), listOf(soon, past), today)!!.photo.id)
    }

    @Test fun `photos of archived or missing trips are never brought back`() {
        val photos = listOf(photo(1, past.id, today.minusDays(38)), photo(2, 99, today.minusDays(5)))
        assertNull(HomeStory.memory(photos, listOf(past.copy(archived = true)), today))
        assertNull(HomeStory.memory(emptyList(), listOf(past), today))
    }

    // The other trips ----------------------------------------------------------------------------

    @Test fun `other journeys leave out the lead and archived trips, soonest first then most recent`() {
        val archived = trip(6, today.plusDays(5), today.plusDays(6), archived = true)
        val trips = listOf(older, later, past, soon, ongoing, archived)
        val others = HomeStory.others(trips, spotlight(trips), today)
        assertEquals(listOf(soon.id, later.id, past.id, older.id), others.map { it.id })
        assertEquals(2, HomeStory.others(trips, spotlight(trips), today, limit = 2).size)
    }

    @Test fun `tile labels`() {
        assertEquals("Happening now", HomeStory.tileLabel(ongoing, today))
        assertTrue(HomeStory.tileLabel(past, today).contains("2026"))
        assertTrue(HomeStory.tileLabel(soon, today).contains("13"))
    }
}
