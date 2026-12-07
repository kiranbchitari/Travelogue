package com.travelogue.app.domain

import com.travelogue.app.data.db.entity.DiaryEntryEntity
import com.travelogue.app.data.db.entity.ExpenseEntity
import com.travelogue.app.data.db.entity.HotelEntity
import com.travelogue.app.data.db.entity.ItineraryActivityEntity
import com.travelogue.app.data.db.entity.ItineraryDayEntity
import com.travelogue.app.data.db.entity.PhotoOwner
import com.travelogue.app.data.db.entity.PlaceEntity
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One line under "Added today" in Trip mode. [at] is null when the item has a day but no time. */
sealed interface DayItem {
    val at: LocalTime?

    /** A place checked in to, or given this day as its visit date. */
    data class Visit(val place: PlaceEntity, override val at: LocalTime?) : DayItem

    /** A stay that begins this day. */
    data class Stay(val hotel: HotelEntity, override val at: LocalTime?) : DayItem

    data class Spend(val expense: ExpenseEntity, val paidBy: String?) : DayItem {
        override val at: LocalTime? get() = expense.time
    }

    /** Gallery photos taken close together, shown as one line. */
    data class Shots(val photos: List<TripPhotoEntity>) : DayItem {
        override val at: LocalTime get() = photos.first().takenAt.toLocalTime()
    }

    data class Note(val entry: DiaryEntryEntity) : DayItem {
        override val at: LocalTime get() = entry.dateTime.toLocalTime()
    }
}

/** Everything Trip mode shows for one day of a trip. */
data class TripDay(
    val date: LocalDate,
    /** 1-based, within the trip's dates. */
    val number: Int,
    val count: Int,
    val planned: List<ItineraryActivityEntity> = emptyList(),
    val items: List<DayItem> = emptyList(),
    /** The day's expenses in the trip's currency. */
    val spent: Double = 0.0,
    /** Expenses left out of [spent] because their currency has no rate. */
    val unconverted: Int = 0,
) {
    val isFirst get() = number <= 1
    val isLast get() = number >= count
}

object TripDays {
    /** Photos added within this long of each other share a line. */
    private val SHOTS_GAP: Duration = Duration.ofMinutes(30)
    private val longDate = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())

    /** The day Trip mode opens on: today during the trip, its first day before, its last day after. */
    fun defaultDate(trip: TripEntity, today: LocalDate): LocalDate = clamp(trip, today)

    fun clamp(trip: TripEntity, date: LocalDate): LocalDate = when {
        date.isBefore(trip.startDate) -> trip.startDate
        date.isAfter(trip.endDate) -> trip.endDate
        else -> date
    }

    /** "Monday, 3 August · today". Only the days next to today get a word. */
    fun label(date: LocalDate, today: LocalDate): String {
        val word = when (date.toEpochDay() - today.toEpochDay()) {
            0L -> "today"
            -1L -> "yesterday"
            1L -> "tomorrow"
            else -> null
        }
        val text = date.format(longDate)
        return if (word == null) text else "$text · $word"
    }

    /** The headings change with the day: "Planned for today" or "Planned for this day". */
    fun plannedHeading(date: LocalDate, today: LocalDate) = if (date == today) "Planned for today" else "Planned for this day"
    /** A day still to come has nothing "added" yet: what is listed there are the places and stays planned for it. */
    fun addedHeading(date: LocalDate, today: LocalDate) = when {
        date == today -> "Added today"
        date.isAfter(today) -> "Also on this day"
        else -> "Added that day"
    }
    fun spentHeading(date: LocalDate, today: LocalDate) = if (date == today) "Spent today" else "Spent that day"

    fun build(
        trip: TripEntity,
        date: LocalDate,
        days: List<ItineraryDayEntity>,
        activities: List<ItineraryActivityEntity>,
        places: List<PlaceEntity>,
        hotels: List<HotelEntity>,
        expenses: List<ExpenseEntity>,
        photos: List<TripPhotoEntity>,
        diary: List<DiaryEntryEntity>,
        travellerNames: Map<Long, String>,
        converter: CurrencyConverter,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TripDay {
        val day = clamp(trip, date)
        val dayIds = days.filter { it.date == day }.map { it.id }.toSet()
        val planned = activities.filter { it.dayId in dayIds }
            .sortedWith(compareBy<ItineraryActivityEntity> { it.sortOrder }.thenBy(nullsLast()) { it.startTime }.thenBy { it.id })

        val spends = expenses.filter { it.date == day }
        val converted = spends.map { converter.toBase(it.amount, it.currency) }

        val items = buildList<DayItem> {
            places.filter { it.visitDate == day }.forEach { add(DayItem.Visit(it, addedAt(it.createdAt, day, zone))) }
            hotels.filter { it.checkIn == day }.forEach { add(DayItem.Stay(it, addedAt(it.createdAt, day, zone))) }
            spends.forEach { add(DayItem.Spend(it, it.paidByTravellerId?.let(travellerNames::get))) }
            addAll(shots(photos.filter { it.ownerType == PhotoOwner.GENERAL && it.takenAt.toLocalDate() == day }))
            diary.filter { it.dateTime.toLocalDate() == day }.forEach { add(DayItem.Note(it)) }
        }.sortedWith(compareBy(nullsFirst()) { it.at })

        return TripDay(
            date = day,
            number = (day.toEpochDay() - trip.startDate.toEpochDay()).toInt() + 1,
            count = trip.days.coerceAtLeast(1),
            planned = planned,
            items = items,
            spent = converted.filterNotNull().sum(),
            unconverted = converted.count { it == null },
        )
    }

    /** The time something was added, when it was added on the day it belongs to. */
    private fun addedAt(createdAt: Long, day: LocalDate, zone: ZoneId): LocalTime? {
        val at = Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDateTime()
        return if (at.toLocalDate() == day) at.toLocalTime().withSecond(0).withNano(0) else null
    }

    private fun shots(photos: List<TripPhotoEntity>): List<DayItem.Shots> {
        val groups = mutableListOf<MutableList<TripPhotoEntity>>()
        photos.sortedWith(compareBy<TripPhotoEntity> { it.takenAt }.thenBy { it.id }).forEach { p ->
            val last = groups.lastOrNull()?.last()
            if (last != null && Duration.between(last.takenAt, p.takenAt) <= SHOTS_GAP) groups.last() += p else groups += mutableListOf(p)
        }
        return groups.map { DayItem.Shots(it) }
    }

    /**
     * The trip Home offers Trip mode for: one that is underway today and has not been asked about.
     * With two at once, the one that started later is the one being travelled.
     */
    fun offer(trips: List<TripEntity>, today: LocalDate, answered: Set<String>): TripEntity? = trips
        .filter { !it.archived && !today.isBefore(it.startDate) && !today.isAfter(it.endDate) && it.uuid !in answered }
        .maxWithOrNull(compareBy<TripEntity> { it.startDate }.thenBy { it.id })

    /** "Kerala Backwaters starts today", or from the second day "Day 3 of Kerala Backwaters". */
    fun offerTitle(trip: TripEntity, today: LocalDate): String {
        val n = (today.toEpochDay() - trip.startDate.toEpochDay()).toInt() + 1
        return if (n <= 1) "${trip.name} starts today" else "Day $n of ${trip.name}"
    }
}
