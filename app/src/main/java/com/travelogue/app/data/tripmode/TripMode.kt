package com.travelogue.app.data.tripmode

import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.repository.TripRepository
import com.travelogue.app.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface TripModeState {
    /** Not read from the phone yet: draw neither Home nor the trip. */
    data object Loading : TripModeState
    data object Off : TripModeState
    data class On(val tripId: Long) : TripModeState
}

/**
 * Trip mode narrows the whole app to one trip: a single page for the day you are on, with no tabs
 * and no way to the other trips until you leave it. It belongs to this phone and changes no data.
 *
 * The trip is remembered by uuid, which survives a restore. If that trip is not on the phone (it was
 * deleted, or you left it) the full app shows.
 */
class TripMode(
    private val settings: SettingsRepository,
    private val trips: TripRepository,
    private val scope: CoroutineScope,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TripModeState> = settings.tripModeTrip
        .flatMapLatest { uuid ->
            if (uuid == null) flowOf(TripModeState.Off)
            else trips.observeTrips().map { all -> stateFor(uuid, all) }
        }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, TripModeState.Loading)

    fun start(trip: TripEntity) { scope.launch { settings.setTripModeTrip(trip.uuid) } }

    /**
     * Back to the full app. Leaving during the trip also answers Home's offer for it: someone who
     * has just switched Trip mode off should not be asked to switch it on. Trying it out weeks
     * before the trip leaves the offer for the day the trip starts.
     */
    fun leave() {
        scope.launch {
            val uuid = settings.tripModeTrip.first()
            val trip = uuid?.let { id -> trips.observeTrips().first().firstOrNull { it.uuid == id } }
            settings.setTripModeTrip(null)
            if (trip != null && underway(trip, LocalDate.now())) settings.declineTripMode(trip.uuid)
        }
    }

    companion object {
        fun underway(trip: TripEntity, today: LocalDate): Boolean = !today.isBefore(trip.startDate) && !today.isAfter(trip.endDate)

        fun stateFor(uuid: String?, trips: List<TripEntity>): TripModeState =
            trips.firstOrNull { uuid != null && it.uuid == uuid }?.let { TripModeState.On(it.id) } ?: TripModeState.Off
    }
}
