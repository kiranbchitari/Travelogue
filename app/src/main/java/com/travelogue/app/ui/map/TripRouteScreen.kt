package com.travelogue.app.ui.map

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.CircleIconButton
import com.travelogue.app.core.designsystem.components.EmptyState
import com.travelogue.app.core.designsystem.components.LoadingState
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.db.entity.PhotoOwner
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.location.RoadRoutes
import com.travelogue.app.data.repository.JournalRepository
import com.travelogue.app.data.repository.PhotoRepository
import com.travelogue.app.data.repository.TripRepository
import com.travelogue.app.domain.RouteStop
import com.travelogue.app.domain.TripRoute
import com.travelogue.app.domain.TripRoutes
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.Nav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

data class TripRouteState(
    val trip: TripEntity? = null,
    val route: TripRoute = TripRoute.Empty,
    /** Photos attached to each place, by place id. */
    val photos: Map<Long, Int> = emptyMap(),
    val loaded: Boolean = false,
)

class TripRouteViewModel(trips: TripRepository, journal: JournalRepository, photos: PhotoRepository, roads: RoadRoutes, tripId: Long) : ViewModel() {
    val state: StateFlow<TripRouteState> = combine(trips.observeTrip(tripId), journal.observePlaces(tripId), photos.observeForTrip(tripId)) { trip, places, shots ->
        TripRouteState(
            trip = trip,
            route = TripRoutes.build(places, LocalDate.now()),
            photos = shots.filter { it.ownerType == PhotoOwner.PLACE }.mapNotNull { it.ownerId }.groupingBy { it }.eachCount(),
            loaded = true,
        )
    }
        .onEach { roads.load(it.route) }
        .combine(roads.legs) { state, legs -> state.copy(route = state.route.withRoads(legs)) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TripRouteState())
}

/** The trip's route on a map you can move around, with the stops listed in a sheet underneath. */
@Composable
fun TripRouteScreen(nav: Nav, tripId: Long) {
    val vm = appViewModel(key = "route-$tripId") { TripRouteViewModel(trips, journal, photos, roads, tripId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val c = Travel.colors
    val density = LocalDensity.current
    val route = state.route
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize().background(c.background)) {
        when {
            !state.loaded -> LoadingState()
            route.isEmpty -> EmptyState(
                Icons.Rounded.Map,
                "No route yet",
                "Places you've visited appear here once they have a visit date and a location.",
                actionLabel = "Go back",
                onAction = nav::back,
                modifier = Modifier.align(Alignment.Center),
            )
            else -> {
                val sheetDp = with(density) { sheetHeight.toDp().value.toInt() }
                RouteMap(
                    route,
                    Modifier.fillMaxSize(),
                    interactive = true,
                    selected = selected,
                    insets = MapInsets(left = 48, top = topInset.value.toInt() + 84, right = 48, bottom = sheetDp + 40),
                    onSelect = { selected = if (selected == it) null else it },
                )
                // Just above the sheet: the route is kept clear of that strip, so the credit never covers a stop.
                MapCredit(Modifier.align(Alignment.BottomEnd).padding(bottom = sheetDp.dp + 8.dp, end = Space.lg))
                RouteSheet(
                    route, state, selected,
                    onSelect = { selected = if (selected == it) null else it },
                    onOpenPlace = nav::place,
                    modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetHeight = it.height },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Space.lg, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, nav::back, Modifier.shadow(6.dp, CircleShape), contentDescription = "Back")
            state.trip?.let { trip ->
                Spacer(Modifier.width(Space.md))
                Text(
                    trip.name,
                    style = Travel.type.label,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).shadow(6.dp, Shapes.pill).background(c.card, Shapes.pill).padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun RouteSheet(
    route: TripRoute,
    state: TripRouteState,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onOpenPlace: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Travel.colors
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val maxList = (LocalConfiguration.current.screenHeightDp * 0.34f).dp
    Column(
        modifier
            .fillMaxWidth()
            .shadow(16.dp, shape)
            .background(c.card, shape)
            .navigationBarsPadding()
            .padding(horizontal = Space.lg)
            .padding(top = Space.md, bottom = Space.md),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(width = 38.dp, height = 4.dp).background(c.line, CircleShape))
        Spacer(Modifier.height(Space.md))
        Text("The route", style = Travel.type.title, color = c.ink, modifier = Modifier.padding(horizontal = Space.sm))
        val dates = Fmt.dateRange(route.stops.first().firstDate, route.stops.last().lastDate)
        Text(
            "${RouteText.summary(route)} · $dates",
            style = Travel.type.bodySmall, color = c.inkSoft,
            modifier = Modifier.padding(horizontal = Space.sm).padding(top = 2.dp, bottom = Space.md),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maxList)) {
            items(route.stops, key = { it.number }) { stop ->
                StopRow(stop, state.photos, on = stop.number == selected, onClick = { onSelect(stop.number) }, onOpenPlace = onOpenPlace)
            }
        }
        if (route.stops.size > 1) {
            Text(
                RouteText.note(route),
                style = Travel.type.bodySmall, color = c.inkFaint,
                modifier = Modifier.padding(horizontal = Space.sm).padding(top = Space.sm),
            )
        }
        if (route.roadLegs > 0) {
            // The roads are OpenStreetMap's, which anyone can correct: its routing service asks for this link.
            val links = LocalUriHandler.current
            Text(
                "Road looks wrong? Fix it on OpenStreetMap",
                style = Travel.type.bodySmall, color = c.accent,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(Shapes.sm)
                    .clickable { runCatching { links.openUri(FIX_THE_MAP) } }
                    .padding(horizontal = Space.sm, vertical = 4.dp),
            )
        }
    }
}

private const val FIX_THE_MAP = "https://www.openstreetmap.org/fixthemap"

@Composable
private fun StopRow(stop: RouteStop, photos: Map<Long, Int>, on: Boolean, onClick: () -> Unit, onOpenPlace: (Long) -> Unit) {
    val c = Travel.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(Shapes.md)
            .background(if (on) c.backgroundDeep else c.card)
            .clickable(onClick = onClick)
            .animateContentSize()
            .padding(horizontal = Space.md, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).background(c.accent, CircleShape), contentAlignment = Alignment.Center) {
                Text(stop.number.toString(), style = Travel.type.label, color = c.onAccent)
            }
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Row {
                    Text(stop.name, style = Travel.type.label, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (stop.extraPlaces > 0) Text("  +${stop.extraPlaces} nearby", style = Travel.type.bodySmall, color = c.inkFaint, maxLines = 1)
                }
                Text(stopDetail(stop, photos), style = Travel.type.bodySmall, color = c.inkFaint)
            }
            if (stop.number > 1) {
                Spacer(Modifier.width(Space.sm))
                Text(RouteText.km(stop.kmFromPrevious), style = Travel.type.bodySmall, color = c.inkSoft)
            }
        }
        if (on) {
            Spacer(Modifier.height(6.dp))
            stop.places.forEach { place ->
                Row(
                    Modifier.fillMaxWidth().clip(Shapes.sm).clickable { onOpenPlace(place.id) }.padding(start = 38.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(place.name, style = Travel.type.body, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Open place", tint = c.inkFaint, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** "Sat, 1 Aug – Sun, 2 Aug · 7 photos". */
private fun stopDetail(stop: RouteStop, photos: Map<Long, Int>): String {
    val dates = if (stop.firstDate == stop.lastDate) Fmt.weekdayShort(stop.firstDate) else "${Fmt.weekdayShort(stop.firstDate)} – ${Fmt.weekdayShort(stop.lastDate)}"
    val count = stop.places.sumOf { photos[it.id] ?: 0 }
    return if (count == 0) dates else "$dates · $count ${if (count == 1) "photo" else "photos"}"
}
