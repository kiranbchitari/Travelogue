package com.travelogue.app.ui.trips.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.travelogue.app.data.db.entity.*
import com.travelogue.app.data.sync.ActivityEntry
import com.travelogue.app.data.sync.TripMember
import com.travelogue.app.di.AppContainer
import com.travelogue.app.domain.Analytics
import com.travelogue.app.domain.CurrencyConverter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TripDetailState(
    val loaded: Boolean = false,
    val trip: TripEntity? = null,
    val travellers: List<TravellerEntity> = emptyList(),
    val total: Double = 0.0,
    val unconvertedCurrencies: Set<String> = emptySet(),
    val expenseCount: Int = 0,
    val recentExpenses: List<ExpenseEntity> = emptyList(),
    val categories: Map<Long, ExpenseCategoryEntity> = emptyMap(),
    val hotels: List<HotelEntity> = emptyList(),
    val placesCount: Int = 0,
    val photoCount: Int = 0,
    val recentDiary: List<DiaryEntryEntity> = emptyList(),
    val diaryCount: Int = 0,
    /** People on the trip once it has synced, owner first. Two or more means it's shared. */
    val members: List<TripMember> = emptyList(),
    /** False only for viewers of someone else's trip. */
    val canEdit: Boolean = true,
    /** The signed-in user's id, or null when signed out. */
    val meId: String? = null,
) {
    val shared get() = members.size >= 2
}

private data class People(val members: List<TripMember>, val canEdit: Boolean, val meId: String?)

private data class Money(
    val trip: TripEntity?,
    val expenses: List<ExpenseEntity>,
    val rates: List<CurrencyRateEntity>,
    val categories: List<ExpenseCategoryEntity>,
    val travellers: List<TravellerEntity>,
)

private data class Journal(
    val hotels: List<HotelEntity>,
    val places: List<PlaceEntity>,
    val photos: List<TripPhotoEntity>,
    val diary: List<DiaryEntryEntity>,
)

class TripDetailViewModel(
    private val c: AppContainer,
    val tripId: Long,
    /** False when the trip was opened from one line of the Notifications list: its other new activity stays new. */
    private val marksActivitySeen: Boolean = true,
) : ViewModel() {

    val state: StateFlow<TripDetailState> = combine(
        combine(
            c.trips.observeTrip(tripId), c.expenses.observeForTrip(tripId), c.trips.observeRates(tripId),
            c.expenses.observeCategories(), c.trips.observeTravellers(tripId), ::Money,
        ),
        combine(
            c.journal.observeHotels(tripId), c.journal.observePlaces(tripId), c.photos.observeForTrip(tripId),
            c.diary.observeForTrip(tripId), ::Journal,
        ),
        combine(c.sharing.members(tripId), c.sharing.canEdit(tripId), c.accounts.account) { people, edit, a -> People(people, edit, a?.id) },
    ) { m, j, people ->
        val trip = m.trip
        if (trip == null) {
            TripDetailState(loaded = true)
        } else {
            val conv = CurrencyConverter(trip.currency, m.rates.associate { it.currency to it.rate })
            TripDetailState(
                loaded = true,
                trip = trip,
                travellers = m.travellers,
                total = Analytics.tripTotal(m.expenses, conv),
                unconvertedCurrencies = m.expenses.map { it.currency }.filterNot { conv.hasRate(it) }.toSet(),
                expenseCount = m.expenses.size,
                recentExpenses = m.expenses.take(5), // DAO orders newest first
                categories = m.categories.associateBy { it.id },
                hotels = j.hotels,
                placesCount = j.places.size,
                photoCount = j.photos.size,
                recentDiary = j.diary.take(3),
                diaryCount = j.diary.size,
                members = people.members,
                canEdit = people.canEdit,
                meId = people.meId,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TripDetailState())

    /**
     * True when this is someone else's shared trip that we joined. Deleting it then only takes us off
     * the trip (the sync calls leave_trip); it stays for everyone else.
     */
    val joined: StateFlow<Boolean> = combine(c.sharing.observeTripSync(tripId), c.accounts.account) { row, a ->
        a != null && row?.owner != null && row.owner != a.id
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** What other people did on this trip, newest first (empty unless it's shared). */
    val activity: StateFlow<List<ActivityEntry>> = c.sharing.activity(tripId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _newSince = MutableStateFlow(Long.MAX_VALUE)
    /** Activity after this time is new to the user: it happened since they last opened the trip. */
    val newSince: StateFlow<Long> = _newSince

    /**
     * Lines already opened one at a time from the Notifications list: they are not new here either.
     * It only grows while this screen is up, so what is marked new stays marked until the trip is closed.
     */
    val readActivity: StateFlow<Set<String>> = c.sharing.activityRead
        .runningFold(emptySet<String>()) { all, now -> all + now }
        .stateIn(viewModelScope, SharingStarted.Eagerly, c.sharing.activityRead.value)

    init {
        // Opening the trip clears its "new" badge; what was new stays marked on this screen.
        viewModelScope.launch {
            _newSince.value = c.sharing.activitySeenAt(tripId)
            if (marksActivitySeen) c.sharing.markActivitySeen(tripId)
        }
    }

    override fun onCleared() {
        // Anything that arrived while the trip was open has been seen too.
        if (marksActivitySeen) c.appScope.launch { c.sharing.markActivitySeen(tripId) }
    }

    /** Pull to refresh: syncs now. Returns false when it didn't work (the status line says why). */
    suspend fun refresh(): Boolean = c.sync.syncNow().isSuccess

    fun setStatus(status: TripStatus) = viewModelScope.launch { c.trips.setStatus(tripId, status) }

    fun setArchived(archived: Boolean) = viewModelScope.launch { c.trips.setArchived(tripId, archived) }

    /** Runs in the app scope so it completes even though the screen is closed right away. */
    fun delete() = c.appScope.launch { c.trips.delete(tripId) }
}
