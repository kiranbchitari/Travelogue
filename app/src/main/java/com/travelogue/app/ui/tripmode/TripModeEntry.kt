package com.travelogue.app.ui.tripmode

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.components.pressable
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.tripmode.TripModeState
import com.travelogue.app.domain.TripDays
import com.travelogue.app.ui.common.appContainer
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Trip mode is announced the same way wherever it is offered: a card in the colours of the bottom
 * bar (dark, with its bright accent), which nothing else on a page uses. It is the look of the
 * "TRIP MODE" pill on the page it leads to, so the two are recognisably the same thing.
 */
@Composable
private fun ModeCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Travel.colors
    Column(
        modifier
            .fillMaxWidth()
            .shadow(if (c.isDark) 0.dp else 10.dp, Shapes.lg, ambientColor = Color(0x22000000), spotColor = Color(0x33000000))
            .clip(Shapes.lg)
            .background(c.bar)
            .border(1.dp, Color.White.copy(alpha = if (c.isDark) 0.1f else 0f), Shapes.lg)
            .padding(Space.lg),
        content = content,
    )
}

@Composable
private fun ModeLabel() {
    val c = Travel.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(c.barAccent, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text("TRIP MODE", style = Travel.type.overline, color = c.barAccent)
    }
}

/** The bright button on the dark card. [wide] fills the card; otherwise it is as wide as its words. */
@Composable
private fun ModeButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, wide: Boolean = false) {
    val c = Travel.colors
    Row(
        modifier
            .pressable(onClick)
            .clip(Shapes.pill)
            .background(c.barAccent)
            .heightIn(min = 46.dp)
            .padding(start = Space.xl, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Travel.type.titleSmall, color = c.bar, maxLines = 1, modifier = if (wide) Modifier.weight(1f) else Modifier)
        Spacer(Modifier.width(Space.md))
        Box(Modifier.size(34.dp).background(c.bar, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = c.barAccent, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * On a trip's page: what Trip mode is, and the button that starts it. While the app is already in
 * Trip mode for this trip (the page was opened from a notification) the button leaves it instead.
 */
@Composable
fun TripModeCard(trip: TripEntity, modifier: Modifier = Modifier) {
    val c = Travel.colors
    val tripMode = appContainer().tripMode
    val mode by tripMode.state.collectAsStateWithLifecycle()
    val on = (mode as? TripModeState.On)?.tripId == trip.id
    ModeCard(modifier) {
        ModeLabel()
        Spacer(Modifier.height(Space.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (on) "This trip only is on" else "Show only this trip", style = Travel.type.title, color = c.onBar)
                Spacer(Modifier.height(2.dp))
                Text(
                    "One page for the day you're on. The rest of the app hides until you leave.",
                    style = Travel.type.bodySmall, color = c.onBar.copy(alpha = 0.72f),
                )
            }
            Spacer(Modifier.width(Space.md))
            ModeButton(if (on) "Leave" else "Start", onClick = { if (on) tripMode.leave() else tripMode.start(trip) })
        }
    }
}

/**
 * On Home, while a trip is underway: one offer to switch the app to that trip. Either answer settles
 * it, and it is not made again for the same trip. Draws nothing when there is nothing to offer.
 */
@Composable
fun TripModeOffer(modifier: Modifier = Modifier) {
    val container = appContainer()
    val c = Travel.colors
    val scope = rememberCoroutineScope()
    val tripsFlow = remember(container) { container.trips.observeTrips() }
    val trips by tripsFlow.collectAsStateWithLifecycle(emptyList())
    // Null until read, so the card doesn't flash up for a trip already answered.
    val answered by container.settings.tripModeDeclined.collectAsStateWithLifecycle(null)
    val today = LocalDate.now()
    val trip = answered?.let { TripDays.offer(trips, today, it) } ?: return

    ModeCard(modifier) {
        ModeLabel()
        Spacer(Modifier.height(Space.sm))
        Text(TripDays.offerTitle(trip, today), style = Travel.type.title, color = c.onBar, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text("Switch the app to this trip only? One page for the day you're on, until you leave.", style = Travel.type.bodySmall, color = c.onBar.copy(alpha = 0.72f))
        Spacer(Modifier.height(Space.lg))
        ModeButton("Start Trip mode", onClick = { container.tripMode.start(trip) }, modifier = Modifier.fillMaxWidth(), wide = true)
        Text(
            "Not now",
            style = Travel.type.label, color = c.onBar.copy(alpha = 0.72f), textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Space.xs)
                .clip(Shapes.sm)
                .clickable(role = Role.Button) { scope.launch { container.settings.declineTripMode(trip.uuid) } }
                .padding(vertical = Space.sm),
        )
    }
}
