package com.travelogue.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.sync.TripNotice
import com.travelogue.app.domain.coverFrame
import com.travelogue.app.ui.account.DuskArt
import com.travelogue.app.ui.account.InvitationsCard
import com.travelogue.app.ui.account.InvitesViewModel
import com.travelogue.app.ui.common.appContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.common.tabContentPadding
import com.travelogue.app.ui.holidays.HolidayHomeCard
import com.travelogue.app.ui.navigation.MemoriesRoute
import com.travelogue.app.ui.navigation.Nav
import com.travelogue.app.ui.navigation.TripTab
import com.travelogue.app.ui.navigation.TripsRoute
import com.travelogue.app.ui.status.SyncRefreshBox
import com.travelogue.app.ui.status.SyncStatusLine
import com.travelogue.app.ui.tripmode.TripModeOffer
import com.travelogue.app.ui.trips.MemoryTile
import com.travelogue.app.ui.trips.NewPhotoTag
import com.travelogue.app.ui.trips.PhotoTag
import com.travelogue.app.ui.trips.members.MemberAvatars
import com.travelogue.app.ui.trips.rememberTripMembers
import com.travelogue.app.ui.trips.rememberUnseenActivity
import java.time.LocalDate
import java.time.LocalTime

/**
 * Home tells one story instead of listing everything: a greeting that knows what today means, the
 * one trip that matters now with a single suggested next step, a photo brought back for today, and
 * the other trips. Nothing here asks for data entry; the rest of the app is a tap into the trip.
 */
@Composable
fun HomeScreen(nav: Nav) {
    val vm = appViewModel(key = "home") { HomeViewModel(this) }
    val s by vm.state.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    val unreadActivity by vm.unreadActivity.collectAsStateWithLifecycle()

    SyncRefreshBox(Modifier.fillMaxSize()) {
      BoxWithConstraints(Modifier.fillMaxSize()) {
        val padding = tabContentPadding()
        // The lead card is as tall as the screen allows, so its button is in view without scrolling
        // on a small phone and the photo gets room on a large one.
        val heroHeight = (maxHeight - padding.calculateTopPadding() - padding.calculateBottomPadding() - GREETING_ROOM)
            .coerceAtLeast(330.dp)
            .coerceAtMost((maxWidth - Space.gutter * 2) / 0.82f)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item { Greeting(line = s.line, unread = unreadActivity + notices.size, onNotifications = nav::notifications) }

            if (!s.loaded) {
                item { LoadingState() }
                return@LazyColumn
            }

            items(notices, key = { "notice-${it.id}" }) { n ->
                NoticeCard(n, onDismiss = { vm.dismissNotice(n.id) }, Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md).animateItem())
            }
            item { InvitationsCard(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md)) }
            // While a trip is underway: one offer to show only that trip.
            item(key = "trip-mode") { TripModeOffer(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md)) }

            if (!s.hasTrips) {
                item { FirstTrip(heroHeight, onCreate = nav::newTrip) }
                return@LazyColumn
            }

            // The trip that matters today, and the one thing to do next.
            val spot = s.spotlight
            if (spot != null) {
                item(key = "spotlight") {
                    SpotlightCard(
                        spot,
                        heroHeight,
                        onOpen = { nav.trip(spot.trip.id) },
                        onStep = { nav.take(spot) },
                        modifier = Modifier.padding(horizontal = Space.gutter),
                    )
                }
            }

            // A photo brought back for today.
            val memory = s.memory
            if (memory != null) {
                item(key = "memory") {
                    SectionHeader(
                        if (memory.yearsAgo > 0) "On this day" else "A memory for today",
                        actionLabel = "All memories",
                        onAction = { nav.tab(MemoriesRoute) },
                        modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl, bottom = Space.md),
                    )
                    MemoryCard(memory, onClick = { nav.photo(0, memory.photo.id) }, Modifier.padding(horizontal = Space.gutter))
                }
                if (s.morePhotos.size >= 2) {
                    item(key = "more-photos") {
                        LazyRow(
                            Modifier.padding(top = Space.md),
                            contentPadding = PaddingValues(horizontal = Space.gutter),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            items(s.morePhotos, key = { it.id }) { p -> MemoryTile(p, onClick = { nav.photo(0, p.id) }, width = 104.dp, height = 132.dp) }
                        }
                    }
                }
            } else if (spot != null && spot.step != NextStep.ADD_PHOTOS && spot.step != NextStep.ADD_TODAYS_PHOTOS && spot.step != NextStep.OPEN) {
                // No photos anywhere yet: say what this space is for, quietly, without a second big button.
                item(key = "memory-hint") {
                    MemoryHint(spot.trip.name, onClick = { nav.tripGallery(spot.trip.id) }, Modifier.padding(horizontal = Space.gutter).padding(top = Space.xl))
                }
            }

            if (s.others.isNotEmpty()) {
                item(key = "others") {
                    SectionHeader(
                        "Your other journeys",
                        actionLabel = "All trips",
                        onAction = { nav.tab(TripsRoute) },
                        modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl, bottom = Space.md),
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        items(s.others, key = { it.id }) { t -> JourneyTile(t, HomeStory.tileLabel(t, s.today), onClick = { nav.trip(t.id) }) }
                    }
                }
            }

            // Looking ahead, kept to the end so it never competes with the trip above.
            item(key = "next") {
                SectionHeader(
                    "Dreaming of the next one?",
                    modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl, bottom = Space.md),
                )
                SecondaryButton("Plan a new trip", nav::newTrip, Modifier.padding(horizontal = Space.gutter).fillMaxWidth(), icon = Icons.Rounded.Add)
                HolidayHomeCard(nav::holidays, Modifier.padding(horizontal = Space.gutter).padding(top = Space.md))
            }
        }
      }
    }
}

/** Roughly what the greeting above the lead card takes up. */
private val GREETING_ROOM = 210.dp

/** Where the spotlight's one suggested step leads. */
private fun Nav.take(s: Spotlight) = when (s.step) {
    NextStep.ADD_TODAYS_PHOTOS, NextStep.ADD_PHOTOS -> tripGallery(s.trip.id)
    NextStep.ADD_FIRST_PLACE -> placeEditor(s.trip.id)
    NextStep.SEE_PLAN -> trip(s.trip.id, TripTab.ITINERARY)
    NextStep.RELIVE -> tripTimeline(s.trip.id)
    NextStep.OPEN -> trip(s.trip.id)
}

@Composable
private fun Greeting(line: String, unread: Int, onNotifications: () -> Unit) {
    // Invitations waiting for an answer count too (the same list the card below shows).
    val invites by appViewModel { InvitesViewModel(this) }.invites.collectAsStateWithLifecycle()
    val hour = LocalTime.now().hour
    val profile by appContainer().profiles.profile.collectAsStateWithLifecycle()
    val first = profile?.name?.trim()?.substringBefore(' ')?.takeIf { it.isNotBlank() && it.length <= 14 }
    val part = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    val greeting = if (first != null) "$part, $first." else "$part."
    LargeHeader(
        overline = Fmt.weekday(LocalDate.now()), title = greeting, modifier = Modifier.padding(bottom = Space.xs),
        trailing = { NotificationBell(unread + invites.size, onNotifications) },
    )
    // What today means for the user's travels: "13 days until Goa.", "Remember Kyoto?".
    if (line.isNotBlank()) {
        Text(
            line,
            style = Travel.type.bodyLarge,
            color = Travel.colors.inkSoft,
            modifier = Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.sm),
        )
    }
    // Only shows when sync needs attention (offline, failed, waiting, downloading).
    SyncStatusLine(Modifier.padding(horizontal = Space.gutter).padding(top = Space.xs), quietWhenOk = true)
    Spacer(Modifier.height(Space.lg))
}

/** The way to the Notifications screen, with how many things are waiting there. */
@Composable
private fun NotificationBell(count: Int, onClick: () -> Unit) {
    Box {
        CircleIconButton(
            if (count > 0) Icons.Rounded.Notifications else Icons.Rounded.NotificationsNone,
            onClick,
            contentDescription = if (count > 0) "Notifications, $count new" else "Notifications",
        )
        if (count > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                    .clip(CircleShape)
                    .background(Travel.colors.gold)
                    .border(2.dp, Travel.colors.background, CircleShape)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (count > 99) "99+" else count.toString(),
                    style = Travel.type.overline.copy(letterSpacing = 0.sp, fontSize = 10.sp),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A shared trip that left this phone: removed from it, or deleted by its owner. */
@Composable
internal fun NoticeCard(notice: TripNotice, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val tint = if (notice.reason == TripNotice.DELETED) Travel.colors.danger else Travel.colors.gold
    SurfaceCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = Space.lg, top = Space.md, bottom = Space.md, end = Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(if (notice.reason == TripNotice.DELETED) Icons.Rounded.DeleteOutline else Icons.Rounded.PersonOff, tint, size = 38.dp, iconSize = 19.dp)
            Spacer(Modifier.width(Space.md))
            Text(notice.message, style = Travel.type.body, color = Travel.colors.inkSoft, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = Travel.colors.inkFaint, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * What Home's photo cards take from the theme, so the first thing on screen changes with the look
 * the user picked: the shade under the words, the button and the small print. Ink & paper keeps a
 * black shade and a white button; the scenic themes use the colours of their bottom bar.
 */
private class CardLook(
    val shade: Color,
    val button: Color,
    val onButton: Color,
    val arrow: Color,
    val onArrow: Color,
    val overline: Color,
    val buttonShape: Shape,
)

@Composable
@ReadOnlyComposable
private fun cardLook(): CardLook {
    val c = Travel.colors
    if (!Travel.theme.hasBackdrop) {
        val ink = Color(0xFF111111)
        return CardLook(Color.Black, Color.White, ink, ink, Color.White, Color.White.copy(alpha = 0.85f), Shapes.pill)
    }
    val deep = lerp(c.bar, Color.Black, 0.35f)
    return CardLook(shade = deep, button = c.barAccent, onButton = deep, arrow = deep, onArrow = c.barAccent, overline = c.barAccent, buttonShape = Shapes.button)
}

/** The theme's shade rising from the bottom of a photo, for words to sit on. */
@Composable
private fun BoxScope.Shade(look: CardLook, heightFraction: Float, strength: Float) {
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .fillMaxHeight(heightFraction)
            .background(Brush.verticalGradient(listOf(Color.Transparent, look.shade.copy(alpha = strength * 0.6f), look.shade.copy(alpha = strength)))),
    )
}

/** The one button on a lead card: the only thing on the photo asking to be pressed. */
@Composable
private fun StepButton(text: String, look: CardLook, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(onClick)
            .clip(look.buttonShape)
            .background(look.button)
            .heightIn(min = 54.dp)
            .padding(start = Space.xxl, end = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Travel.type.titleSmall, color = look.onButton, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box(Modifier.size(32.dp).clip(CircleShape).background(look.arrow), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = look.onArrow, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * The trip Home leads with: its cover nearly filling the screen, what it is to the user today, and
 * one button for the next thing to do. Tapping anywhere else opens the trip.
 */
@Composable
private fun SpotlightCard(s: Spotlight, height: Dp, onOpen: () -> Unit, onStep: () -> Unit, modifier: Modifier = Modifier) {
    val trip = s.trip
    val c = Travel.colors
    val look = cardLook()
    val members = rememberTripMembers(trip.id)
    val unseen = rememberUnseenActivity(trip.id)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .pressable(onOpen)
            .shadow(if (c.isDark) 0.dp else 16.dp, Shapes.xl, ambientColor = Color(0x1A000000), spotColor = Color(0x38000000))
            .clip(Shapes.xl),
    ) {
        CoverImage(trip.coverPath, trip.coverFrame, Modifier.matchParentSize(), contentDescription = trip.name, fallbackSeed = trip.uuid)
        Shade(look, 0.85f, 0.92f)
        Row(Modifier.align(Alignment.TopStart).padding(Space.lg), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            PhotoTag(HomeStory.tag(s), dot = trip.status.color())
            if (unseen > 0) NewPhotoTag(unseen)
        }
        if (members.size >= 2) {
            MemberAvatars(members, Modifier.align(Alignment.TopEnd).padding(Space.lg), size = 30.dp, ring = Color.White.copy(alpha = 0.9f))
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.xl)) {
            val place = listOf(trip.destination, trip.country).filter { it.isNotBlank() }.joinToString(" · ")
            if (place.isNotBlank()) {
                Text(place.uppercase(), style = Travel.type.overline, color = look.overline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
            }
            Text(trip.name, style = Travel.type.display, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarMonth, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "${Fmt.dateRange(trip.startDate, trip.endDate)} · ${Fmt.days(trip.days)}",
                    style = Travel.type.body, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(Space.xl))
            StepButton(s.step.label, look, onStep)
        }
    }
}

/** One photo, large: its caption (or its trip) and when it was. */
@Composable
private fun MemoryCard(m: Memory, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val caption = m.photo.caption.trim()
    val date = Fmt.date(m.photo.takenAt.toLocalDate())
    Box(modifier.fillMaxWidth().aspectRatio(1.25f).pressable(onClick).clip(Shapes.lg)) {
        PhotoImage(m.photo.relativePath, Modifier.matchParentSize(), contentDescription = caption.ifBlank { "Photo from ${m.trip.name}" })
        Shade(cardLook(), 0.6f, 0.85f)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.lg)) {
            Text(
                caption.ifBlank { m.trip.name },
                style = Travel.type.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                when {
                    m.yearsAgo == 1 -> "A year ago today · ${m.trip.name}"
                    m.yearsAgo > 1 -> "${m.yearsAgo} years ago today · ${m.trip.name}"
                    caption.isBlank() -> date
                    else -> "${m.trip.name} · $date"
                },
                style = Travel.type.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Shown until there is a first photo: what the memory space is for. */
@Composable
private fun MemoryHint(tripName: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(Space.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.PhotoCamera, Travel.colors.gold)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text("Your memories will live here", style = Travel.type.titleSmall, color = Travel.colors.ink)
                Text(
                    "Add a few photos to $tripName and one will greet you each day.",
                    style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Travel.colors.inkFaint)
        }
    }
}

/** A smaller trip, for the row of other journeys: cover, name and when. */
@Composable
private fun JourneyTile(trip: TripEntity, label: String, onClick: () -> Unit) {
    val unseen = rememberUnseenActivity(trip.id)
    Box(Modifier.size(width = 156.dp, height = 204.dp).pressable(onClick).clip(Shapes.lg)) {
        CoverImage(trip.coverPath, trip.coverFrame, Modifier.matchParentSize(), contentDescription = trip.name, fallbackSeed = trip.uuid)
        Shade(cardLook(), 0.7f, 0.9f)
        if (unseen > 0) Box(Modifier.align(Alignment.TopStart).padding(Space.sm)) { NewPhotoTag(unseen) }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.md)) {
            Text(trip.name, style = Travel.type.titleSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(label, style = Travel.type.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Before the first trip: the theme's own scenery (the sign-in page's sunset in Ink & paper), one
 * sentence and one button.
 */
@Composable
private fun FirstTrip(height: Dp, onCreate: () -> Unit) {
    val look = cardLook()
    Box(Modifier.padding(horizontal = Space.gutter).fillMaxWidth().height(height).clip(Shapes.xl)) {
        if (Travel.theme.hasBackdrop) {
            SceneArt(Modifier.matchParentSize())
            Shade(look, 0.8f, 0.94f)
        } else {
            DuskArt(Modifier.matchParentSize())
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.xl)) {
            Text("Every journey starts with a name.", style = Travel.type.display.copy(fontSize = 30.sp, lineHeight = 34.sp), color = Color.White)
            Spacer(Modifier.height(Space.sm))
            Text(
                "Tell us where you're going. Plans, photos and everything else can come later.",
                style = Travel.type.body, color = Color.White.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(Space.xl))
            StepButton("Plan your first trip", look, onCreate)
        }
    }
}
