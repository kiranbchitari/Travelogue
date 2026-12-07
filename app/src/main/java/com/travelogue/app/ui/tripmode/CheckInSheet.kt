package com.travelogue.app.ui.tripmode

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.travelogue.app.core.designsystem.components.FormField
import com.travelogue.app.core.designsystem.components.Overline
import com.travelogue.app.core.designsystem.components.PrimaryButton
import com.travelogue.app.core.designsystem.components.TravelSheet
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.location.Here
import com.travelogue.app.data.location.HereFinder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

private const val WAIT_FOR_POSITION = 6_000L

/** How far the sheet has got with "where am I". */
private sealed interface Where {
    data object Finding : Where
    data class Found(val here: Here) : Where
    /** The user said no to location. [asked] is true once the system's question has been answered here. */
    data class NotAllowed(val asked: Boolean) : Where
    data object NotFound : Where
}

/**
 * Check in: adds where you are to the trip. The address comes from the phone's location; the name is
 * typed, because a position alone can't tell a houseboat from the jetty it is tied to. Location is
 * asked for here, the first time, and a check-in still works without it.
 */
@Composable
fun CheckInSheet(
    tripName: String,
    date: LocalDate,
    today: LocalDate,
    saving: Boolean,
    finder: HereFinder,
    onDismiss: () -> Unit,
    onCheckIn: (name: String, kind: CheckInKind, nights: Int, here: Here?) -> Unit,
) {
    val context = LocalContext.current
    var where by remember { mutableStateOf<Where>(if (finder.allowed()) Where.Finding else Where.NotAllowed(asked = false)) }
    var attempt by remember { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(CheckInKind.PLACE) }
    var nights by rememberSaveable { mutableIntStateOf(1) }

    // Registered here, in the page, not inside the sheet's own window.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        if (answer.values.any { it }) { where = Where.Finding; attempt++ } else where = Where.NotAllowed(asked = true)
    }
    val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    LaunchedEffect(Unit) { if (!finder.allowed()) ask.launch(permissions) }
    // Coming back from the phone's settings with location now allowed.
    LifecycleResumeEffect(Unit) {
        if (where is Where.NotAllowed && finder.allowed()) { where = Where.Finding; attempt++ }
        onPauseOrDispose { }
    }
    LaunchedEffect(attempt) {
        if (where is Where.Finding) where = finder.find()?.let { Where.Found(it) } ?: if (finder.allowed()) Where.NotFound else Where.NotAllowed(asked = true)
    }

    // Tapped while the position is still on its way: hold the check-in a moment for it, so a quick
    // typist doesn't lose the address and the spot on the map.
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (!waiting) return@LaunchedEffect
        withTimeoutOrNull(WAIT_FOR_POSITION) { snapshotFlow { where }.first { it !is Where.Finding } }
        waiting = false
        onCheckIn(name, kind, nights, (where as? Where.Found)?.here)
    }

    TravelSheet(onDismiss = onDismiss, title = "Check in", fullHeight = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding()) {
            Text("Adds where you are to $tripName.", style = Travel.type.body, color = Travel.colors.inkSoft)
            Spacer(Modifier.height(Space.lg))

            when (val w = where) {
                Where.Finding -> WhereCard(null, "Finding where you are…", "This takes a few seconds.")
                is Where.Found -> WhereCard(
                    Icons.Rounded.Place, w.here.headline,
                    listOfNotNull("Found from your location", w.here.region).joinToString(" · "),
                )
                is Where.NotAllowed -> WhereCard(
                    Icons.Rounded.LocationOff, "Location is off for Travelogue",
                    "You can still check in. The place just won't have an address or a spot on the map.",
                    action = if (w.asked) "Open settings" else "Allow location",
                    onAction = {
                        if (w.asked) {
                            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                        } else ask.launch(permissions)
                    },
                )
                Where.NotFound -> WhereCard(
                    Icons.Rounded.LocationOff, "Couldn't find where you are",
                    "Check that the phone's location is turned on. You can still check in without it.",
                    action = "Try again",
                    onAction = { where = Where.Finding; attempt++ },
                )
            }

            Spacer(Modifier.height(Space.lg))
            FormField("What is this place called?", name, { name = it.take(120) }, placeholder = "Its name", capitalization = KeyboardCapitalization.Words)

            Spacer(Modifier.height(Space.lg))
            Overline("It is a")
            Spacer(Modifier.height(Space.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                CheckInKind.entries.forEach { k -> KindPill(k.label, selected = k == kind, Modifier.weight(1f)) { kind = k } }
            }

            Spacer(Modifier.height(Space.lg))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Box2(if (kind == CheckInKind.HOTEL) "Check-in" else "Visited", Modifier.weight(1f).fillMaxHeight()) {
                    Text(if (date == today) "Today, ${Fmt.dayMonth(date)}" else Fmt.weekdayShort(date), style = Travel.type.titleSmall, color = Travel.colors.ink, maxLines = 1)
                }
                if (kind == CheckInKind.HOTEL) {
                    Box2("Nights", Modifier.weight(1f).fillMaxHeight()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(Fmt.nights(nights), style = Travel.type.titleSmall, color = Travel.colors.ink, maxLines = 1, modifier = Modifier.weight(1f))
                            Stepper(Icons.Rounded.Remove, "One night fewer", enabled = nights > 1) { nights-- }
                            Spacer(Modifier.width(6.dp))
                            Stepper(Icons.Rounded.Add, "One night more", enabled = nights < TripModeViewModel.MAX_NIGHTS) { nights++ }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Space.xl))
            PrimaryButton(
                "Check in",
                onClick = { if (where is Where.Finding) waiting = true else onCheckIn(name, kind, nights, (where as? Where.Found)?.here) },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Check,
                enabled = name.isNotBlank(),
                loading = saving || waiting,
            )
        }
    }
}

@Composable
private fun WhereCard(icon: ImageVector?, title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    val c = Travel.colors
    Row(
        Modifier.fillMaxWidth().clip(Shapes.lg).background(c.backgroundDeep).padding(Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(if (icon == Icons.Rounded.Place) c.accent else c.card, CircleShape), contentAlignment = Alignment.Center) {
            when (icon) {
                null -> CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Icons.Rounded.Place -> Icon(icon, null, tint = c.onAccent, modifier = Modifier.size(20.dp))
                else -> Icon(icon, null, tint = c.inkSoft, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = Travel.type.titleSmall, color = c.ink)
            Text(detail, style = Travel.type.bodySmall, color = c.inkSoft)
            if (action != null) {
                Text(
                    action, style = Travel.type.label, color = c.accent,
                    modifier = Modifier.padding(top = 2.dp).clip(Shapes.sm).clickable(role = Role.Button, onClick = onAction).padding(vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun KindPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Travel.colors
    Box(
        modifier
            .clip(Shapes.pill)
            .background(if (selected) c.accent else c.card)
            .border(1.dp, if (selected) c.accent else c.line, Shapes.pill)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = Travel.type.label, color = if (selected) c.onAccent else c.inkSoft, maxLines = 1)
    }
}

/** A labelled box, for the date and the number of nights. */
@Composable
private fun Box2(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Travel.colors
    Column(modifier.clip(Shapes.md).background(c.card).border(1.dp, c.line, Shapes.md).padding(horizontal = Space.lg, vertical = Space.md), verticalArrangement = Arrangement.Center) {
        Overline(label)
        Spacer(Modifier.height(4.dp))
        content()
    }
}

@Composable
private fun Stepper(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Travel.colors
    Box(
        Modifier.size(30.dp).alpha(if (enabled) 1f else 0.4f).clip(CircleShape).background(c.backgroundDeep).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = c.ink, modifier = Modifier.size(16.dp))
    }
}
