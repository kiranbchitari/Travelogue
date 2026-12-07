package com.travelogue.app.ui.tripmode

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.travelogue.app.data.db.entity.ActivityStatus
import com.travelogue.app.data.db.entity.DiaryEntryEntity
import com.travelogue.app.data.db.entity.HotelEntity
import com.travelogue.app.data.db.entity.ItineraryActivityEntity
import com.travelogue.app.data.db.entity.ItineraryDayEntity
import com.travelogue.app.data.db.entity.PhotoOwner
import com.travelogue.app.data.db.entity.PlaceCategory
import com.travelogue.app.data.db.entity.PlaceEntity
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import com.travelogue.app.data.location.Here
import com.travelogue.app.di.AppContainer
import com.travelogue.app.domain.TripDay
import com.travelogue.app.domain.TripDays
import com.travelogue.app.ui.expenses.tripMoneyFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What a check-in is saved as. */
enum class CheckInKind(val label: String) { PLACE("Place"), HOTEL("Hotel"), RESTAURANT("Restaurant") }

data class TripModeUi(
    val loaded: Boolean = false,
    val trip: TripEntity? = null,
    val day: TripDay? = null,
    val today: LocalDate = LocalDate.now(),
    /** False only for viewers of someone else's trip. */
    val canEdit: Boolean = true,
    /** Budget minus everything spent so far, or null when the trip has no budget. */
    val remaining: Double? = null,
    /** Everything spent on the trip, shown when there is no budget to count down from. */
    val spentOnTrip: Double = 0.0,
)

private data class Plan(
    val days: List<ItineraryDayEntity>,
    val activities: List<ItineraryActivityEntity>,
    val places: List<PlaceEntity>,
    val hotels: List<HotelEntity>,
)

private data class Keepsakes(val photos: List<TripPhotoEntity>, val diary: List<DiaryEntryEntity>)

class TripModeViewModel(private val c: AppContainer, val tripId: Long) : ViewModel() {
    /** The day being looked at, or null to follow today. */
    private val picked = MutableStateFlow<LocalDate?>(null)

    private val plan = combine(
        c.journal.observeDays(tripId), c.journal.observeActivities(tripId), c.journal.observePlaces(tripId), c.journal.observeHotels(tripId), ::Plan,
    )
    private val keepsakes = combine(c.photos.observeForTrip(tripId), c.diary.observeForTrip(tripId), ::Keepsakes)

    /** Today's date, and again each midnight, so a page left open moves on to the new day. */
    private val todays = flow {
        while (true) {
            val now = LocalDateTime.now()
            emit(now.toLocalDate())
            delay(Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMillis().coerceAtLeast(0) + 1_000)
        }
    }.distinctUntilChanged()
    private val view = combine(picked, todays) { picked, today -> picked to today }

    val state: StateFlow<TripModeUi> = combine(c.tripMoneyFlow(tripId), plan, keepsakes, c.sharing.canEdit(tripId), view) { money, plan, kept, canEdit, (picked, today) ->
        if (money == null) return@combine TripModeUi(loaded = true, today = today)
        val trip = money.trip
        TripModeUi(
            loaded = true,
            trip = trip,
            day = TripDays.build(
                trip, picked ?: TripDays.defaultDate(trip, today),
                plan.days, plan.activities, plan.places, plan.hotels, money.expenses, kept.photos, kept.diary,
                money.travellerNames, money.converter,
            ),
            today = today,
            canEdit = canEdit,
            remaining = money.finance.remaining.takeIf { trip.budget > 0 },
            spentOnTrip = money.finance.total,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TripModeUi())

    private val _adding = MutableStateFlow(0)
    /** Photos still being copied into the trip. */
    val adding: StateFlow<Int> = _adding.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    fun step(by: Long) {
        val s = state.value
        val trip = s.trip ?: return
        val from = s.day?.date ?: return
        val to = TripDays.clamp(trip, from.plusDays(by))
        // Back on the default day: follow today again, so the page moves on at midnight.
        picked.value = to.takeIf { it != TripDays.defaultDate(trip, LocalDate.now()) }
    }

    /**
     * Finds the plan of the day being looked at, to add something to it. A trip's days are made with
     * the trip; one that is missing (an older trip, or dates changed elsewhere) is made here.
     */
    fun planDay(onReady: (dayId: Long) -> Unit) {
        val s = state.value
        val trip = s.trip ?: return
        val date = s.day?.date ?: return
        viewModelScope.launch {
            val id = runCatching {
                c.journal.getDays(tripId).firstOrNull { it.date == date }?.id ?: run {
                    c.trips.ensureItineraryDays(tripId, trip.startDate, trip.endDate)
                    c.journal.getDays(tripId).firstOrNull { it.date == date }?.id
                }
            }.getOrNull()
            if (id != null) onReady(id) else _messages.tryEmit("Couldn't open this day's plan")
        }
    }

    /** Ticks a planned activity off, or back on. */
    fun toggle(activity: ItineraryActivityEntity) = viewModelScope.launch {
        val next = if (activity.status == ActivityStatus.COMPLETED) ActivityStatus.PLANNED else ActivityStatus.COMPLETED
        runCatching { c.journal.setActivityStatus(activity.id, next) }.onFailure { _messages.tryEmit("Couldn't change this activity") }
    }

    /** Adds gallery photos to the day being looked at: now when that is today, otherwise that day at noon. */
    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val day = state.value.day?.date ?: return
        val at = if (day == LocalDate.now()) LocalDateTime.now().withNano(0) else day.atTime(LocalTime.NOON)
        _adding.update { it + uris.size }
        c.appScope.launch {
            runCatching { c.photos.addPhotos(tripId, uris, PhotoOwner.GENERAL, null, at) }
                .onFailure { _messages.tryEmit(it.message ?: "Couldn't add the photos") }
            _adding.update { (it - uris.size).coerceAtLeast(0) }
        }
    }

    /**
     * Saves where the user is as part of the trip: a hotel stay beginning on the day being looked at,
     * or a place visited that day. [here] is null when the phone could not say where it is.
     */
    fun checkIn(name: String, kind: CheckInKind, nights: Int, here: Here?, onDone: () -> Unit) {
        val s = state.value
        val trip = s.trip ?: return
        val day = s.day?.date ?: return
        val title = name.trim()
        if (title.isEmpty() || _saving.value) return
        _saving.value = true
        viewModelScope.launch {
            runCatching {
                if (kind == CheckInKind.HOTEL) {
                    c.journal.saveHotel(
                        HotelEntity(
                            tripId = tripId, name = title, address = here?.fullAddress.orEmpty(),
                            checkIn = day, checkOut = day.plusDays(nights.coerceIn(1, MAX_NIGHTS).toLong()), currency = trip.currency,
                        ),
                    )
                } else {
                    c.journal.savePlace(
                        PlaceEntity(
                            tripId = tripId, name = title, address = here?.fullAddress.orEmpty(),
                            latitude = here?.point?.latitude, longitude = here?.point?.longitude,
                            category = if (kind == CheckInKind.RESTAURANT) PlaceCategory.RESTAURANT else PlaceCategory.OTHER,
                            visitDate = day,
                        ),
                    )
                    // Without a position, the place is looked for by name behind the scenes.
                    if (here == null) c.locator.fillMissing(tripId)
                }
            }.onSuccess { onDone() }.onFailure { _messages.tryEmit(it.message ?: "Couldn't check in") }
            _saving.value = false
        }
    }

    fun leave() = c.tripMode.leave()

    companion object {
        const val MAX_NIGHTS = 30
    }
}
