package com.travelogue.app.domain

import com.travelogue.app.data.db.entity.ActivityStatus
import com.travelogue.app.data.db.entity.DiaryEntryEntity
import com.travelogue.app.data.db.entity.ExpenseEntity
import com.travelogue.app.data.db.entity.HotelEntity
import com.travelogue.app.data.db.entity.ItineraryActivityEntity
import com.travelogue.app.data.db.entity.ItineraryDayEntity
import com.travelogue.app.data.db.entity.PhotoOwner
import com.travelogue.app.data.db.entity.PlaceEntity
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** What Trip mode shows for one day of a trip, and when Home offers it. */
class TripDayTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val aug1 = LocalDate.of(2026, 8, 1)
    private val aug3 = aug1.plusDays(2)
    private val trip = TripEntity(id = 1, uuid = "kerala", name = "Kerala Backwaters", destination = "Kerala", startDate = aug1, endDate = aug1.plusDays(5), budget = 90000.0, currency = "INR")
    private val converter = CurrencyConverter("INR", mapOf("EUR" to 90.0))

    private fun millis(date: LocalDate, hour: Int, minute: Int) = date.atTime(hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun day(
        date: LocalDate,
        days: List<ItineraryDayEntity> = emptyList(),
        activities: List<ItineraryActivityEntity> = emptyList(),
        places: List<PlaceEntity> = emptyList(),
        hotels: List<HotelEntity> = emptyList(),
        expenses: List<ExpenseEntity> = emptyList(),
        photos: List<TripPhotoEntity> = emptyList(),
        diary: List<DiaryEntryEntity> = emptyList(),
        names: Map<Long, String> = emptyMap(),
    ) = TripDays.build(trip, date, days, activities, places, hotels, expenses, photos, diary, names, converter, utc)

    private fun expense(id: Long, title: String, amount: Double, date: LocalDate, time: LocalTime? = null, currency: String = "INR", paidBy: Long? = null) =
        ExpenseEntity(id = id, tripId = 1, title = title, amount = amount, currency = currency, categoryId = null, date = date, time = time, paidByTravellerId = paidBy)

    private fun photo(id: Long, at: LocalDateTime, owner: PhotoOwner = PhotoOwner.GENERAL) =
        TripPhotoEntity(id = id, tripId = 1, ownerType = owner, relativePath = "p$id.jpg", takenAt = at)

    @Test fun `opens on today during the trip, and on its nearest day outside it`() {
        assertEquals(aug3, TripDays.defaultDate(trip, aug3))
        assertEquals(aug1, TripDays.defaultDate(trip, aug1.minusDays(10)))
        assertEquals(trip.endDate, TripDays.defaultDate(trip, LocalDate.of(2026, 12, 7)))
    }

    @Test fun `numbers the day within the trip and knows its ends`() {
        val first = day(aug1)
        assertEquals(1, first.number)
        assertEquals(6, first.count)
        assertTrue(first.isFirst)
        assertFalse(first.isLast)
        val last = day(aug1.plusDays(5))
        assertEquals(6, last.number)
        assertTrue(last.isLast)
    }

    @Test fun `a day outside the trip is brought back inside it`() {
        assertEquals(aug1, day(aug1.minusDays(3)).date)
        assertEquals(trip.endDate, day(trip.endDate.plusDays(3)).date)
    }

    @Test fun `only that day's plans show, in their set order`() {
        val days = listOf(ItineraryDayEntity(id = 10, tripId = 1, date = aug3), ItineraryDayEntity(id = 11, tripId = 1, date = aug3.plusDays(1)))
        val activities = listOf(
            ItineraryActivityEntity(id = 1, tripId = 1, dayId = 10, name = "Village canoe ride", startTime = LocalTime.of(16, 0), sortOrder = 1),
            ItineraryActivityEntity(id = 2, tripId = 1, dayId = 10, name = "Board the houseboat", startTime = LocalTime.of(12, 0), sortOrder = 0, status = ActivityStatus.COMPLETED),
            ItineraryActivityEntity(id = 3, tripId = 1, dayId = 11, name = "Drive to Munnar"),
        )
        assertEquals(listOf("Board the houseboat", "Village canoe ride"), day(aug3, days, activities).planned.map { it.name })
        assertTrue(day(aug1, days, activities).planned.isEmpty())
    }

    @Test fun `what was added is listed by time, untimed things first`() {
        val d = day(
            aug3,
            places = listOf(PlaceEntity(id = 1, tripId = 1, name = "Kashi Art Café", visitDate = aug3, createdAt = millis(aug3, 13, 15))),
            hotels = listOf(HotelEntity(id = 1, tripId = 1, name = "Lakes & Lagoons Houseboat", checkIn = aug3, checkOut = aug3.plusDays(1), currency = "INR", createdAt = millis(aug3, 12, 10))),
            expenses = listOf(expense(1, "Houseboat, all meals", 16500.0, aug3, LocalTime.of(12, 25)), expense(2, "Tip", 200.0, aug3)),
            diary = listOf(DiaryEntryEntity(id = 1, tripId = 1, title = "On the water", dateTime = aug3.atTime(18, 0))),
        )
        assertEquals(
            listOf("Tip", "Lakes & Lagoons Houseboat", "Houseboat, all meals", "Kashi Art Café", "On the water"),
            d.items.map {
                when (it) {
                    is DayItem.Visit -> it.place.name
                    is DayItem.Stay -> it.hotel.name
                    is DayItem.Spend -> it.expense.title
                    is DayItem.Note -> it.entry.title
                    is DayItem.Shots -> "photos"
                }
            },
        )
        assertEquals(LocalTime.of(12, 10), d.items[1].at)
    }

    @Test fun `things from other days stay out`() {
        val d = day(
            aug3,
            places = listOf(PlaceEntity(id = 1, tripId = 1, name = "Fort Kochi Beach", visitDate = aug1), PlaceEntity(id = 2, tripId = 1, name = "Wishlist", visitDate = null)),
            hotels = listOf(HotelEntity(id = 1, tripId = 1, name = "Old Harbour Hotel", checkIn = aug1, checkOut = aug3, currency = "INR")),
            expenses = listOf(expense(1, "Ferry", 40.0, aug1)),
            photos = listOf(photo(1, aug1.atTime(9, 0))),
            diary = listOf(DiaryEntryEntity(id = 1, tripId = 1, title = "Arrival", dateTime = aug1.atTime(20, 0))),
        )
        assertTrue(d.items.isEmpty())
        assertEquals(0.0, d.spent, 0.0)
    }

    @Test fun `a place given the day later has no check-in time`() {
        val later = day(aug3, places = listOf(PlaceEntity(id = 1, tripId = 1, name = "Vembanad Lake", visitDate = aug3, createdAt = millis(aug3.plusDays(20), 9, 0))))
        assertNull(later.items.single().at)
    }

    @Test fun `photos taken close together share a line`() {
        val shots = day(
            aug3,
            photos = listOf(
                photo(1, aug3.atTime(13, 40)), photo(2, aug3.atTime(13, 52)), photo(3, aug3.atTime(14, 20)),
                photo(4, aug3.atTime(17, 30)),
                // Belongs to a diary entry: shown with the entry, not as a gallery line.
                photo(5, aug3.atTime(13, 45), PhotoOwner.DIARY),
            ),
        ).items.filterIsInstance<DayItem.Shots>()
        assertEquals(listOf(listOf(1L, 2L, 3L), listOf(4L)), shots.map { s -> s.photos.map { it.id } })
        assertEquals(LocalTime.of(13, 40), shots.first().at)
    }

    @Test fun `spending is totalled in the trip's currency and says who paid`() {
        val d = day(
            aug3,
            expenses = listOf(
                expense(1, "Houseboat", 16500.0, aug3, paidBy = 7),
                expense(2, "Coffee", 4.0, aug3, currency = "EUR"),
                expense(3, "Souvenir", 20.0, aug3, currency = "USD"),
            ),
            names = mapOf(7L to "Nikhil"),
        )
        assertEquals(16500.0 + 360.0, d.spent, 0.001)
        assertEquals(1, d.unconverted)
        assertEquals("Nikhil", d.items.filterIsInstance<DayItem.Spend>().first { it.expense.id == 1L }.paidBy)
    }

    @Test fun `the day is described relative to today`() {
        assertTrue(TripDays.label(aug3, aug3).endsWith(" · today"))
        assertTrue(TripDays.label(aug3.minusDays(1), aug3).endsWith(" · yesterday"))
        assertTrue(TripDays.label(aug3.plusDays(1), aug3).endsWith(" · tomorrow"))
        assertFalse(TripDays.label(aug1, aug3).contains("·"))
        assertEquals("Planned for today", TripDays.plannedHeading(aug3, aug3))
        assertEquals("Added that day", TripDays.addedHeading(aug1, aug3))
        assertEquals("Added today", TripDays.addedHeading(aug3, aug3))
        assertEquals("Also on this day", TripDays.addedHeading(aug3.plusDays(1), aug3))
        assertEquals("Spent that day", TripDays.spentHeading(aug1, aug3))
    }

    @Test fun `home offers trip mode for a trip that is underway and not yet answered`() {
        val goa = trip.copy(id = 2, uuid = "goa", name = "Goa", startDate = aug3, endDate = aug3.plusDays(2))
        val past = trip.copy(id = 3, uuid = "past", startDate = aug1.minusDays(30), endDate = aug1.minusDays(20))
        val archived = trip.copy(id = 4, uuid = "old", archived = true)
        val all = listOf(trip, goa, past, archived)

        assertNull(TripDays.offer(all, aug1.minusDays(1), emptySet()))
        assertEquals("kerala", TripDays.offer(all, aug1, emptySet())?.uuid)
        // Two at once: the one that began later.
        assertEquals("goa", TripDays.offer(all, aug3, emptySet())?.uuid)
        assertEquals("kerala", TripDays.offer(all, aug3, setOf("goa"))?.uuid)
        assertNull(TripDays.offer(all, aug3, setOf("goa", "kerala")))
        assertNull(TripDays.offer(all, trip.endDate.plusDays(1), emptySet()))
    }

    @Test fun `the offer names the trip and the day`() {
        assertEquals("Kerala Backwaters starts today", TripDays.offerTitle(trip, aug1))
        assertEquals("Day 3 of Kerala Backwaters", TripDays.offerTitle(trip, aug3))
    }
}
