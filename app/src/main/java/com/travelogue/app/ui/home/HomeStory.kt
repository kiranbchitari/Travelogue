package com.travelogue.app.ui.home

import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import com.travelogue.app.ui.trips.isOngoing
import com.travelogue.app.ui.trips.isPast
import java.time.LocalDate

/** Why a trip is the one Home is about today. */
enum class Moment {
    /** The trip is happening. */
    NOW,
    /** The next trip to look forward to. */
    NEXT,
    /** Nothing ahead: the most recent trip, to look back on. */
    LAST,
}

/**
 * The one thing Home suggests doing. Only one is ever offered, so nobody has to work out where to
 * start; everything else is a tap away inside the trip.
 */
enum class NextStep(val label: String) {
    ADD_TODAYS_PHOTOS("Add today's photos"),
    ADD_FIRST_PLACE("Add a place you want to see"),
    SEE_PLAN("See the plan"),
    RELIVE("Relive this trip"),
    ADD_PHOTOS("Add your photos"),
    OPEN("Open trip"),
}

/** The trip Home leads with. [daysAway] is for [Moment.NEXT], [dayNumber] for [Moment.NOW]. */
data class Spotlight(
    val trip: TripEntity,
    val moment: Moment,
    val step: NextStep,
    val daysAway: Int = 0,
    val dayNumber: Int = 0,
) {
    /** The destination, or the trip's name when no destination was given. */
    val where: String get() = trip.destination.ifBlank { trip.name }
}

/** A photo brought back for today. [yearsAgo] is set when it was taken on this date in an earlier year. */
data class Memory(val photo: TripPhotoEntity, val trip: TripEntity, val yearsAgo: Int = 0)

/**
 * Decides what Home shows: which trip to lead with, the one next step to suggest, the sentence under
 * the greeting and the photo to bring back. Plain functions of the data and today's date, so the
 * same phone shows the same Home all day and something new tomorrow.
 */
object HomeStory {

    /**
     * The trip to lead with: one that is happening, else the next one coming up, else the last one
     * finished. Archived trips are never picked. Null when there is nothing to show.
     */
    fun spotlight(
        trips: List<TripEntity>,
        today: LocalDate,
        placeCount: (Long) -> Int,
        memoryCount: (Long) -> Int,
        canEdit: (Long) -> Boolean,
    ): Spotlight? {
        val live = trips.filterNot { it.archived }
        live.filter { it.isOngoing(today) }.maxByOrNull { it.startDate }?.let { t ->
            val day = (today.toEpochDay() - t.startDate.toEpochDay()).toInt() + 1
            return Spotlight(t, Moment.NOW, if (canEdit(t.id)) NextStep.ADD_TODAYS_PHOTOS else NextStep.OPEN, dayNumber = day)
        }
        live.filter { !it.isPast(today) && it.startDate.isAfter(today) }.minByOrNull { it.startDate }?.let { t ->
            val days = (t.startDate.toEpochDay() - today.toEpochDay()).toInt()
            val step = if (canEdit(t.id) && placeCount(t.id) == 0) NextStep.ADD_FIRST_PLACE else NextStep.SEE_PLAN
            return Spotlight(t, Moment.NEXT, step, daysAway = days)
        }
        live.filter { it.isPast(today) }.maxByOrNull { it.endDate }?.let { t ->
            val step = when {
                memoryCount(t.id) > 0 -> NextStep.RELIVE
                canEdit(t.id) -> NextStep.ADD_PHOTOS
                else -> NextStep.OPEN
            }
            return Spotlight(t, Moment.LAST, step)
        }
        return null
    }

    /** The sentence under the greeting: what today means for the user's travels. */
    fun line(s: Spotlight?, hasTrips: Boolean): String = when {
        s == null -> if (hasTrips) "Where to next?" else "Where shall we go first?"
        s.moment == Moment.NOW && s.trip.days == 1 -> "You're in ${s.where} today."
        s.moment == Moment.NOW -> "You're in ${s.where}. Day ${s.dayNumber} of ${s.trip.days}."
        s.moment == Moment.NEXT && s.daysAway == 1 -> "${s.where} is tomorrow."
        s.moment == Moment.NEXT && s.daysAway <= 7 -> "Only ${s.daysAway} days until ${s.where}."
        s.moment == Moment.NEXT && s.daysAway < 60 -> "${s.daysAway} days until ${s.where}."
        s.moment == Moment.NEXT -> "${s.where} is on the horizon."
        else -> "Remember ${s.where}?"
    }

    /** The label on the trip's card. */
    fun tag(s: Spotlight): String = when (s.moment) {
        Moment.NOW -> "Happening now"
        Moment.NEXT -> if (s.daysAway == 1) "Tomorrow" else if (s.daysAway < 60) "In ${s.daysAway} days" else "Coming up"
        Moment.LAST -> "Your last trip"
    }

    /** A short label for a trip in the "other journeys" row: "In 40 days", "Happening now", "Dec 2025". */
    fun tileLabel(trip: TripEntity, today: LocalDate): String = when {
        trip.isOngoing(today) -> "Happening now"
        trip.isPast(today) -> Fmt.monthYear(trip.startDate)
        else -> Fmt.countdown(trip.startDate, today)
    }

    /**
     * The photo to bring back today. One taken on this date in an earlier year wins ("On this day");
     * otherwise a different photo each day, the same one all day, with favourites getting every other
     * day when there are any. Photos of archived or deleted trips are left out.
     */
    fun memory(photos: List<TripPhotoEntity>, trips: List<TripEntity>, today: LocalDate): Memory? {
        val byId = trips.filterNot { it.archived }.associateBy { it.id }
        val all = photos.filter { it.tripId in byId }.sortedBy { it.id }
        // A memory is from before today, unless photos dated ahead are all there is.
        val pool = all.filter { !it.takenAt.toLocalDate().isAfter(today) }.ifEmpty { all }
        if (pool.isEmpty()) return null

        val onThisDay = pool.filter {
            val d = it.takenAt.toLocalDate()
            d.year < today.year && d.monthValue == today.monthValue && d.dayOfMonth == today.dayOfMonth
        }
        if (onThisDay.isNotEmpty()) {
            val p = onThisDay.sortedWith(compareByDescending<TripPhotoEntity> { it.isFavourite }.thenBy { it.id }).first()
            return Memory(p, byId.getValue(p.tripId), yearsAgo = today.year - p.takenAt.year)
        }

        val day = today.toEpochDay()
        val favourites = pool.filter { it.isFavourite }
        val from = if (favourites.isNotEmpty() && day % 2 == 0L) favourites else pool
        val p = from[Math.floorMod(day, from.size.toLong()).toInt()]
        return Memory(p, byId.getValue(p.tripId))
    }

    /** The other trips, most relevant first: happening, then coming up soonest, then most recently finished. */
    fun others(trips: List<TripEntity>, spotlight: Spotlight?, today: LocalDate, limit: Int = 8): List<TripEntity> {
        val rest = trips.filter { !it.archived && it.id != spotlight?.trip?.id }
        val (past, ahead) = rest.partition { it.isPast(today) }
        return (ahead.sortedBy { it.startDate } + past.sortedByDescending { it.endDate }).take(limit)
    }
}
