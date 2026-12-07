package com.travelogue.app.ui.tripmode

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.components.CircleIconButton
import com.travelogue.app.core.designsystem.components.Hairline
import com.travelogue.app.core.designsystem.components.LoadingState
import com.travelogue.app.core.designsystem.components.MoneyText
import com.travelogue.app.core.designsystem.components.Overline
import com.travelogue.app.core.designsystem.components.PhotoImage
import com.travelogue.app.core.designsystem.components.PrimaryButton
import com.travelogue.app.core.designsystem.components.SurfaceCard
import com.travelogue.app.core.designsystem.components.Tag
import com.travelogue.app.core.designsystem.components.TravelSheet
import com.travelogue.app.core.designsystem.components.icon
import com.travelogue.app.core.designsystem.components.pressable
import com.travelogue.app.core.designsystem.components.rememberCameraCapture
import com.travelogue.app.core.designsystem.components.rememberImagePicker
import com.travelogue.app.core.designsystem.components.voice
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.db.entity.ActivityStatus
import com.travelogue.app.data.db.entity.ItineraryActivityEntity
import com.travelogue.app.data.db.entity.PlaceCategory
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.domain.DayItem
import com.travelogue.app.domain.TripDay
import com.travelogue.app.domain.TripDays
import com.travelogue.app.ui.common.appContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.Nav
import java.time.LocalDate

/** The colour of notes and of planned times: the one hue the themes don't already use for something else. */
@Composable
private fun plum(): Color = if (Travel.colors.isDark) Color(0xFFDDA6D6) else Color(0xFF8E3C83)

/**
 * The whole app while Trip mode is on: one trip, one day, four things to add, what was planned and
 * what has been added. There are no tabs and no links to the rest of the app. The × is the way out.
 */
@Composable
fun TripModeScreen(nav: Nav, tripId: Long) {
    val vm = appViewModel(key = "trip-mode-$tripId") { TripModeViewModel(this, tripId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val adding by vm.adding.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val finder = appContainer().here
    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }

    var leaving by rememberSaveable { mutableStateOf(false) }
    var checkingIn by rememberSaveable { mutableStateOf(false) }
    var photoSheet by rememberSaveable { mutableStateOf(false) }
    var planSheet by rememberSaveable { mutableStateOf(false) }
    val pick = rememberImagePicker(true) { vm.addPhotos(it) }
    val camera = rememberCameraCapture { vm.addPhotos(listOf(it)) }

    val trip = s.trip
    val day = s.day
    if (!s.loaded || trip == null || day == null) {
        // The trip going missing turns Trip mode off a moment later; until then, nothing to show.
        Box(Modifier.fillMaxSize()) { LoadingState(Modifier.align(Alignment.Center)) }
        return
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.md, bottom = navBottom + Space.xxxl),
    ) {
        item(key = "head") {
            ModePill(onLeave = { leaving = true })
            Spacer(Modifier.height(Space.lg))
            Text(trip.name, style = Travel.type.display, color = Travel.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.lg))
            DayNavigator(day, s.today, onStep = vm::step)
            Spacer(Modifier.height(Space.xl))
        }

        item(key = "actions") {
            if (s.canEdit) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    ActionTile("Check in", Icons.Rounded.Place, Travel.colors.accent, Modifier.weight(1f), filled = true) { checkingIn = true }
                    ActionTile("Expense", Icons.Rounded.Payments, Travel.colors.gold, Modifier.weight(1f)) { nav.expenseEditor(tripId, day = day.date) }
                    ActionTile("Photo", Icons.Rounded.PhotoCamera, Travel.colors.secondary, Modifier.weight(1f)) { photoSheet = true }
                    ActionTile("Note", Icons.Rounded.Edit, plum(), Modifier.weight(1f)) { nav.diaryEditor(tripId, day = day.date) }
                }
            } else {
                Text("You can look through this trip, but not add to it.", style = Travel.type.body, color = Travel.colors.inkSoft)
            }
        }

        item(key = "planned") {
            Overline(TripDays.plannedHeading(day.date, s.today), Modifier.padding(top = Space.xxl, bottom = Space.sm))
            if (day.planned.isEmpty() && !s.canEdit) {
                Text("Nothing was planned for this day.", style = Travel.type.body, color = Travel.colors.inkFaint)
            } else {
                SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    day.planned.forEach { a ->
                        PlannedRow(a, trip, canEdit = s.canEdit, onToggle = { vm.toggle(a) }, onOpen = { nav.activityEditor(tripId, a.id, a.dayId) })
                        if (s.canEdit || a != day.planned.last()) Hairline()
                    }
                    // Plans change on the road: the last line of the plan is always a way to add to it.
                    if (s.canEdit) {
                        AddToPlanRow(
                            if (day.planned.isEmpty()) "Nothing planned yet. Add something" else "Add to the plan",
                            onClick = { planSheet = true },
                        )
                    }
                }
            }
        }

        item(key = "added") {
            Overline(TripDays.addedHeading(day.date, s.today), Modifier.padding(top = Space.xxl, bottom = Space.sm))
            if (adding > 0) {
                Text("Adding $adding ${if (adding == 1) "photo" else "photos"}…", style = Travel.type.bodySmall, color = Travel.colors.inkSoft, modifier = Modifier.padding(bottom = Space.sm))
            }
            if (day.items.isEmpty()) {
                Text(
                    if (s.canEdit) "Nothing yet. Check in, or add an expense, a photo or a note." else "Nothing was added on this day.",
                    style = Travel.type.body, color = Travel.colors.inkFaint,
                )
            } else {
                SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    day.items.forEachIndexed { i, item ->
                        if (i > 0) Hairline()
                        AddedRow(item, trip, ahead = day.date.isAfter(s.today), onClick = { open(nav, item, tripId, s.canEdit) })
                    }
                }
            }
        }

        item(key = "money") {
            Spacer(Modifier.height(Space.lg))
            SurfaceCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Figure(TripDays.spentHeading(day.date, s.today), Fmt.money(day.spent, trip.currency), Modifier.weight(1f))
                    Box(Modifier.fillMaxHeight().width(1.dp).background(Travel.colors.line))
                    val left = s.remaining
                    when {
                        left == null -> Figure("Spent on this trip", Fmt.money(s.spentOnTrip, trip.currency), Modifier.weight(1f))
                        left < 0 -> Figure("Over budget by", Fmt.money(-left, trip.currency), Modifier.weight(1f), color = Travel.colors.danger)
                        else -> Figure("Left in budget", Fmt.money(left, trip.currency), Modifier.weight(1f))
                    }
                }
            }
            if (day.unconverted > 0) {
                Text(
                    "${day.unconverted} ${if (day.unconverted == 1) "expense is" else "expenses are"} in a currency with no rate set, and not counted.",
                    style = Travel.type.bodySmall, color = Travel.colors.inkFaint, modifier = Modifier.padding(top = Space.sm),
                )
            }
        }

        if (s.today.isAfter(trip.endDate)) {
            item(key = "ended") {
                Text(
                    "This trip ended on ${Fmt.dayMonth(trip.endDate)}. Leave Trip mode",
                    style = Travel.type.label, color = Travel.colors.accent, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = Space.lg).clip(Shapes.sm).clickable { leaving = true }.padding(Space.md),
                )
            }
        }
    }

    if (leaving) LeaveDialog(onLeave = { leaving = false; vm.leave() }, onStay = { leaving = false })

    if (photoSheet) {
        TravelSheet(onDismiss = { photoSheet = false }, title = "Add photos") {
            SheetChoice(Icons.Rounded.PhotoCamera, "Take a photo") { photoSheet = false; camera() }
            Spacer(Modifier.height(Space.sm))
            SheetChoice(Icons.Rounded.PhotoLibrary, "Choose from your photos") { photoSheet = false; pick() }
        }
    }

    // A change of plan is not always something to do: it can be a place to go, or somewhere new to stay.
    if (planSheet) {
        TravelSheet(onDismiss = { planSheet = false }, title = "Add to the plan") {
            Text("For ${Fmt.weekdayShort(day.date)}. What is it?", style = Travel.type.body, color = Travel.colors.inkSoft)
            Spacer(Modifier.height(Space.lg))
            SheetChoice(Icons.Rounded.EventAvailable, "Something to do", "A tour, a meal, a ride") {
                planSheet = false
                vm.planDay { dayId -> nav.activityEditor(tripId, dayId = dayId) }
            }
            Spacer(Modifier.height(Space.sm))
            SheetChoice(Icons.Rounded.Place, "A place to visit", "Kept in the trip's places") { planSheet = false; nav.placeEditor(tripId, day = day.date) }
            Spacer(Modifier.height(Space.sm))
            SheetChoice(Icons.Rounded.Hotel, "A hotel stay", "Checking in on this day") { planSheet = false; nav.hotelEditor(tripId, day = day.date) }
        }
    }

    if (checkingIn) {
        CheckInSheet(
            tripName = trip.name,
            date = day.date,
            today = s.today,
            saving = saving,
            finder = finder,
            onDismiss = { checkingIn = false },
            onCheckIn = { name, kind, nights, here -> vm.checkIn(name, kind, nights, here) { checkingIn = false } },
        )
    }
}

/** Everything under "Added today" opens for editing; a viewer gets the page that shows it. */
private fun open(nav: Nav, item: DayItem, tripId: Long, canEdit: Boolean) {
    when (item) {
        is DayItem.Visit -> if (canEdit) nav.placeEditor(tripId, item.place.id) else nav.place(item.place.id)
        is DayItem.Stay -> if (canEdit) nav.hotelEditor(tripId, item.hotel.id) else nav.hotel(item.hotel.id)
        is DayItem.Spend -> nav.expenseEditor(tripId, item.expense.id)
        is DayItem.Shots -> nav.photo(tripId, item.photos.first().id)
        is DayItem.Note -> if (canEdit) nav.diaryEditor(tripId, item.entry.id) else nav.diaryEntry(item.entry.id)
    }
}

/** The dark "TRIP MODE ×" pill: says where you are, and is the one way back to the full app. */
@Composable
private fun ModePill(onLeave: () -> Unit) {
    val c = Travel.colors
    Row(
        Modifier
            .clip(Shapes.pill)
            .background(c.bar)
            .clickable(onClickLabel = "Leave Trip mode", role = Role.Button, onClick = onLeave)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(c.barAccent, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text("TRIP MODE", style = Travel.type.overline, color = c.barAccent)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(26.dp).background(c.onBar.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, contentDescription = "Leave Trip mode", tint = c.onBar, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun DayNavigator(day: TripDay, today: LocalDate, onStep: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(Icons.AutoMirrored.Rounded.ArrowBack, "Previous day", enabled = !day.isFirst) { onStep(-1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Day ${day.number} of ${day.count}", style = Travel.type.titleSmall, color = Travel.colors.ink)
            Text(TripDays.label(day.date, today), style = Travel.type.bodySmall, color = Travel.colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        StepButton(Icons.AutoMirrored.Rounded.ArrowForward, "Next day", enabled = !day.isLast) { onStep(1) }
    }
}

@Composable
private fun StepButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    // At either end of the trip the arrow stays in place, faded, so the day doesn't shift sideways.
    CircleIconButton(icon, { if (enabled) onClick() }, Modifier.alpha(if (enabled) 1f else 0.35f), contentDescription = description, size = 40.dp, iconSize = 18.dp)
}

@Composable
private fun ActionTile(label: String, icon: ImageVector, tint: Color, modifier: Modifier = Modifier, filled: Boolean = false, onClick: () -> Unit) {
    val c = Travel.colors
    Column(
        modifier
            .pressable(onClick)
            .clip(Shapes.lg)
            .background(if (filled) c.accent else c.card)
            .border(1.dp, if (filled) c.accent else c.line, Shapes.lg)
            .padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(40.dp).clip(Shapes.md).background(if (filled) c.onAccent.copy(alpha = 0.16f) else tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (filled) c.onAccent else tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, style = Travel.type.label, color = if (filled) c.onAccent else c.ink, maxLines = 1)
    }
}

/** The circle ticks the activity off; the rest of the line opens it, to change, skip or remove it. */
@Composable
private fun PlannedRow(a: ItineraryActivityEntity, trip: TripEntity, canEdit: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    val c = Travel.colors
    val done = a.status == ActivityStatus.COMPLETED
    val quiet = a.status != ActivityStatus.PLANNED
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = canEdit, onClickLabel = "Change this plan", onClick = onOpen)
            .padding(start = Space.xs, end = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A full-size touch target around the small circle, so a tick is never a mis-tap on the line.
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .clickable(enabled = canEdit, onClickLabel = if (done) "Mark as not done" else "Mark as done", role = Role.Checkbox, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(if (done) c.accent else Color.Transparent).border(1.5.dp, if (done) c.accent else c.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (done) Icon(Icons.Rounded.Check, contentDescription = "Done", tint = c.onAccent, modifier = Modifier.size(16.dp))
            }
        }
        Column(Modifier.weight(1f).padding(vertical = Space.md)) {
            a.startTime?.let { Text(Fmt.time(it).uppercase(), style = Travel.type.overline, color = plum()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    a.name,
                    style = Travel.type.titleSmall.copy(textDecoration = if (done) TextDecoration.LineThrough else null),
                    color = if (quiet) c.inkFaint else c.ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (a.status == ActivityStatus.SKIPPED) {
                    Spacer(Modifier.width(Space.sm))
                    Tag("Skipped", color = c.inkSoft)
                }
            }
            val detail = listOfNotNull(
                a.location.trim().takeIf { it.isNotEmpty() },
                a.estimatedCost?.takeIf { it > 0 }?.let { "about ${Fmt.money(it, trip.currency)}" },
            ).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, style = Travel.type.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (canEdit) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.inkFaint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun AddToPlanRow(label: String, onClick: () -> Unit) {
    val c = Travel.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(start = Space.xs, end = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(26.dp).background(c.accent.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null, tint = c.accent, modifier = Modifier.size(16.dp))
            }
        }
        Text(label, style = Travel.type.titleSmall, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AddedRow(item: DayItem, trip: TripEntity, ahead: Boolean, onClick: () -> Unit) {
    val c = Travel.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = Space.lg, end = Space.lg, top = Space.md, bottom = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(item.at?.let(Fmt::time).orEmpty(), style = Travel.type.bodySmall, color = c.inkFaint, maxLines = 1, modifier = Modifier.width(58.dp))
        when (item) {
            is DayItem.Visit -> {
                val restaurant = item.place.category == PlaceCategory.RESTAURANT
                Badge(if (item.place.category == PlaceCategory.OTHER) Icons.Rounded.Place else item.place.category.icon, c.accent)
                // "Checked in" is for what was added on the day itself; anything else was put there
                // before or after, and on a day still to come it is a plan.
                val verb = when {
                    item.at != null -> "Checked in"
                    ahead -> "To visit"
                    else -> "Visited"
                }
                Words(item.place.name, if (restaurant) "$verb · restaurant" else verb)
            }
            is DayItem.Stay -> {
                Badge(Icons.Rounded.Hotel, c.accent)
                Words(item.hotel.name, "${if (item.at != null) "Checked in" else "Stay begins"} · ${Fmt.nights(item.hotel.nights)}")
            }
            is DayItem.Spend -> {
                Badge(Icons.Rounded.Payments, c.gold)
                Words(item.expense.title, item.paidBy?.let { "Paid by $it" })
                Spacer(Modifier.width(Space.sm))
                MoneyText(Fmt.money(item.expense.amount, item.expense.currency), style = Travel.type.numberSmall)
            }
            is DayItem.Shots -> {
                Badge(Icons.Rounded.PhotoCamera, c.secondary)
                val n = item.photos.size
                Words(if (n == 1) "1 photo" else "$n photos", item.photos.firstNotNullOfOrNull { it.caption.trim().takeIf(String::isNotEmpty) })
                Spacer(Modifier.width(Space.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    item.photos.take(3).forEach { p -> PhotoImage(p.relativePath, Modifier.size(34.dp).clip(Shapes.sm)) }
                }
            }
            is DayItem.Note -> {
                Badge(Icons.Rounded.Edit, plum())
                val entry = item.entry
                Words(entry.title.ifBlank { "Note" }, entry.body.trim().lineSequence().firstOrNull()?.takeIf { it.isNotEmpty() })
            }
        }
    }
}

@Composable
private fun Badge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(36.dp).clip(Shapes.md).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
    Spacer(Modifier.width(Space.md))
}

@Composable
private fun RowScope.Words(title: String, detail: String?) {
    Column(Modifier.weight(1f)) {
        Text(title, style = Travel.type.titleSmall, color = Travel.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!detail.isNullOrBlank()) Text(detail, style = Travel.type.bodySmall, color = Travel.colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Figure(label: String, amount: String, modifier: Modifier = Modifier, color: Color = Travel.colors.ink) {
    Column(modifier.padding(horizontal = Space.lg, vertical = Space.md)) {
        Overline(label)
        Spacer(Modifier.height(4.dp))
        MoneyText(amount, style = Travel.type.numberSmall.copy(fontSize = Travel.type.title.fontSize), color = color)
    }
}

@Composable
private fun SheetChoice(icon: ImageVector, label: String, detail: String? = null, onClick: () -> Unit) {
    val c = Travel.colors
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).background(c.card).border(1.dp, c.line, Shapes.md).clickable(onClick = onClick).padding(horizontal = Space.lg, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Space.md))
        Column {
            Text(label, style = Travel.type.bodyLarge, color = c.ink)
            if (detail != null) Text(detail, style = Travel.type.bodySmall, color = c.inkSoft)
        }
    }
}

/** Leaving is one tap and a clear answer about what it means. Nothing is lost either way. */
@Composable
private fun LeaveDialog(onLeave: () -> Unit, onStay: () -> Unit) {
    val c = Travel.colors
    Dialog(onDismissRequest = onStay) {
        Column(Modifier.fillMaxWidth().clip(Shapes.xl).background(c.cardHigh).border(1.dp, c.line, Shapes.xl).padding(Space.xxl)) {
            Text("Leave Trip mode?".voice(), style = Travel.type.title, color = c.ink)
            Spacer(Modifier.height(Space.sm))
            Text(
                "The full app comes back: all your trips, expenses, memories and settings. Everything added here is already in the trip.",
                style = Travel.type.body, color = c.inkSoft,
            )
            Spacer(Modifier.height(Space.xl))
            PrimaryButton("Leave Trip mode", onLeave, Modifier.fillMaxWidth())
            Text(
                "Stay on this trip",
                style = Travel.type.label, color = c.accent, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = Space.sm).clip(Shapes.sm).clickable(role = Role.Button, onClick = onStay).padding(vertical = Space.md),
            )
        }
    }
}
