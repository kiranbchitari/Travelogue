package com.travelogue.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.travelogue.app.data.db.entity.DiaryEntryEntity
import com.travelogue.app.data.db.entity.PlaceEntity
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import com.travelogue.app.data.sync.TripNotice
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.notifications.notificationItems
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Home is one story, not a dashboard: the trip that matters today with a single next step, a photo
 * brought back for today, and the other trips. Counts and money live on their own tabs.
 */
data class HomeState(
    val loaded: Boolean = false,
    val hasTrips: Boolean = false,
    /** The sentence under the greeting. */
    val line: String = "",
    val spotlight: Spotlight? = null,
    val memory: Memory? = null,
    /** Other recent photos, for the strip under the memory. */
    val morePhotos: List<TripPhotoEntity> = emptyList(),
    val others: List<TripEntity> = emptyList(),
    val today: LocalDate = LocalDate.now(),
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {

    /** Whether the user may add to a trip: always, unless they joined it as a viewer. */
    private val canEdit = combine(c.sharing.membersByTrip, c.accounts.account) { members, account ->
        { tripId: Long -> members[tripId]?.firstOrNull { it.userId == account?.id }?.canEdit ?: true }
    }

    val state: StateFlow<HomeState> = combine(
        c.trips.observeTrips(), c.journal.observeAllPlaces(), c.photos.observeAll(), c.diary.observeAll(), canEdit, ::build,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())

    /** Shared trips the user lost (removed, or the owner deleted them), until dismissed. */
    val notices: StateFlow<List<TripNotice>> = c.sharing.notices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun dismissNotice(id: String) = viewModelScope.launch { c.sharing.dismissNotice(id) }

    /** Lines of shared-trip activity nobody has looked at yet, for the number on the bell. */
    val unreadActivity: StateFlow<Int> = c.notificationItems().map { items -> items.count { it.unread } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private fun build(
        trips: List<TripEntity>,
        places: List<PlaceEntity>,
        photos: List<TripPhotoEntity>,
        diary: List<DiaryEntryEntity>,
        canEdit: (Long) -> Boolean,
    ): HomeState {
        val today = LocalDate.now()
        val placeCounts = places.groupingBy { it.tripId }.eachCount()
        val photoCounts = photos.groupingBy { it.tripId }.eachCount()
        val diaryCounts = diary.groupingBy { it.tripId }.eachCount()
        val spotlight = HomeStory.spotlight(
            trips, today,
            placeCount = { placeCounts[it] ?: 0 },
            memoryCount = { (photoCounts[it] ?: 0) + (diaryCounts[it] ?: 0) },
            canEdit = canEdit,
        )
        val memory = HomeStory.memory(photos, trips, today)
        val liveTrips = trips.filterNot { it.archived }.map { it.id }.toSet()
        return HomeState(
            loaded = true,
            hasTrips = trips.isNotEmpty(),
            line = HomeStory.line(spotlight, trips.isNotEmpty()),
            spotlight = spotlight,
            memory = memory,
            morePhotos = photos.filter { it.tripId in liveTrips && it.id != memory?.photo?.id }.sortedByDescending { it.createdAt }.take(10),
            others = HomeStory.others(trips, spotlight, today),
            today = today,
        )
    }
}
