package com.travelogue.app.ui.memories

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.storage.StorageFullException
import com.travelogue.app.data.db.entity.PhotoOwner
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import com.travelogue.app.data.repository.PhotoRepository
import com.travelogue.app.data.repository.TripRepository
import com.travelogue.app.data.sync.CollaborationRepository
import com.travelogue.app.ui.status.SyncStatusLine
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.Nav
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

private enum class GalleryFilter(val label: String) {
    ALL("All"), FAVOURITES("Favourites"), DIARY("Diary"), HOTELS("Hotels"), PLACES("Places"), GALLERY("Gallery");

    fun matches(p: TripPhotoEntity): Boolean = when (this) {
        ALL -> true
        FAVOURITES -> p.isFavourite
        DIARY -> p.ownerType == PhotoOwner.DIARY
        HOTELS -> p.ownerType == PhotoOwner.HOTEL
        PLACES -> p.ownerType == PhotoOwner.PLACE
        GALLERY -> p.ownerType == PhotoOwner.GENERAL || p.ownerType == PhotoOwner.ACTIVITY
    }
}

data class TripGalleryState(val trip: TripEntity? = null, val photos: List<TripPhotoEntity> = emptyList(), val loaded: Boolean = false)

class TripGalleryViewModel(
    trips: TripRepository,
    private val photos: PhotoRepository,
    sharing: CollaborationRepository,
    private val tripId: Long,
) : ViewModel() {
    val state: StateFlow<TripGalleryState> = combine(trips.observeTrip(tripId), photos.observeForTrip(tripId)) { t, p ->
        TripGalleryState(t, p, true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TripGalleryState())

    /** False for viewers: no adding photos. */
    val canEdit: StateFlow<Boolean> = sharing.canEdit(tripId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    /** Shared with at least one other person. */
    val shared: StateFlow<Boolean> = sharing.members(tripId).map { it.size >= 2 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Ids of photos still waiting to upload. */
    val uploading: StateFlow<Set<Long>> = sharing.waitingToUpload("trip_photos", tripId)
        .map { keys -> keys.mapNotNull { it.toLongOrNull() }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _adding = MutableStateFlow(0)
    /** Number of photos currently being copied in. */
    val adding: StateFlow<Int> = _adding
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _adding.value += uris.size
        viewModelScope.launch {
            try {
                photos.addPhotos(tripId, uris, PhotoOwner.GENERAL, null, defaultPhotoTime(state.value.trip))
                messages.tryEmit(if (uris.size == 1) "Photo added" else "${uris.size} photos added")
            } catch (e: StorageFullException) {
                messages.tryEmit(e.message ?: "Storage is full")
            } catch (e: Exception) {
                messages.tryEmit("Couldn't add photos: ${e.message ?: "unknown error"}")
            } finally {
                _adding.value -= uris.size
            }
        }
    }
}

@Composable
fun TripGalleryScreen(nav: Nav, tripId: Long) {
    val vm = appViewModel(key = "gallery-$tripId") { TripGalleryViewModel(trips, photos, sharing, tripId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val adding by vm.adding.collectAsStateWithLifecycle()
    val canEdit by vm.canEdit.collectAsStateWithLifecycle()
    val shared by vm.shared.collectAsStateWithLifecycle()
    val uploading by vm.uploading.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(GalleryFilter.ALL) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }

    val pick = rememberImagePicker(true) { vm.add(it) }
    val camera = rememberCameraCapture { vm.add(listOf(it)) }
    val trip = state.trip
    val shown = state.photos.filter(filter::matches)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    ScreenScaffold(
        title = "Gallery",
        subtitle = trip?.let { "${it.name} · ${state.photos.size} photo${if (state.photos.size == 1) "" else "s"}" },
        onBack = nav::back,
        actions = { if (canEdit) CircleIconButton(Icons.Rounded.PhotoCamera, camera, contentDescription = "Take a photo") },
        floatingAction = {
            if (canEdit) {
                AccentFab(Icons.Rounded.AddPhotoAlternate, pick, Modifier.navigationBarsPadding(), "Add photos", label = if (adding > 0) "Adding $adding…" else "Add photos")
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = navBottom + 100.dp),
        ) {
            item(key = "filters") {
                ChoiceRow(GalleryFilter.entries, filter, { it.label }, { filter = it })
                Spacer(Modifier.height(Space.lg))
            }
            // "Downloading 12 photos…", "3 photos waiting for Wi-Fi", or an error with Retry.
            item(key = "sync") {
                SyncStatusLine(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md), quietWhenOk = true)
            }
            if (adding > 0) item(key = "adding") { LoadingState() }
            if (!state.loaded) {
                item(key = "loading") { LoadingState() }
            } else if (shown.isEmpty()) {
                item(key = "empty") {
                    if (filter == GalleryFilter.ALL && !canEdit) {
                        EmptyState(Icons.Rounded.PhotoLibrary, "No photos yet", "Photos added to this trip will show up here.")
                    } else if (filter == GalleryFilter.ALL) {
                        EmptyState(
                            Icons.Rounded.PhotoLibrary, "An empty album",
                            if (shared) "Add the photographs that tell this trip's story. Everyone on the trip will see them."
                            else "Add the photographs that tell this trip's story. They're copied safely into the app.",
                            actionLabel = "Add photos", onAction = pick,
                        )
                    } else {
                        EmptyState(Icons.Rounded.PhotoLibrary, "Nothing here", "No ${filter.label.lowercase()} photos for this trip yet.")
                    }
                }
            } else {
                val byDay = shown.groupBy { it.takenAt.toLocalDate() }.toSortedMap()
                byDay.forEach { (date, list) ->
                    item(key = "d-$date") {
                        StoryDayHeader(
                            date, storyDayNumber(date, trip),
                            Modifier.padding(top = Space.sm, bottom = Space.md),
                            trailing = if (list.size == 1) "1 photo" else "${list.size} photos",
                        )
                    }
                    photoGridRows(list, "g-$date", uploading = uploading) { nav.photo(tripId, it.id) }
                    item(key = "ds-$date") { Spacer(Modifier.height(Space.lg)) }
                }
                item(key = "foot") {
                    Text(
                        if (shared) "Photos are shared with everyone on this trip." else "Photos are stored privately on this device.",
                        style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                        modifier = Modifier.fillMaxWidth().padding(Space.gutter),
                    )
                }
            }
        }
    }
}
