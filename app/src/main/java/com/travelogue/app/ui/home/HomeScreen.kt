package com.travelogue.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.travelogue.app.core.designsystem.theme.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.sync.TripNotice
import com.travelogue.app.ui.account.InvitationsCard
import com.travelogue.app.ui.account.InvitesViewModel
import com.travelogue.app.ui.common.appContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.common.tabContentPadding
import com.travelogue.app.ui.holidays.HolidayHomeCard
import com.travelogue.app.ui.navigation.Nav
import com.travelogue.app.ui.navigation.TripTab
import com.travelogue.app.ui.navigation.TripsRoute
import com.travelogue.app.ui.status.SyncRefreshBox
import com.travelogue.app.ui.status.SyncStatusLine
import com.travelogue.app.ui.trips.MemoryTile
import com.travelogue.app.ui.trips.TripHeroCard
import com.travelogue.app.ui.trips.TripRow
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun HomeScreen(nav: Nav) {
    val vm = appViewModel(key = "home") { HomeViewModel(this) }
    val s by vm.state.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    val unreadActivity by vm.unreadActivity.collectAsStateWithLifecycle()

    SyncRefreshBox(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = tabContentPadding()) {
            item { Greeting(unread = unreadActivity + notices.size, onNotifications = nav::notifications) }

            if (!s.loaded) {
                item { LoadingState() }
                return@LazyColumn
            }

            items(notices, key = { "notice-${it.id}" }) { n ->
                NoticeCard(n, onDismiss = { vm.dismissNotice(n.id) }, Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md).animateItem())
            }

            if (s.tripCount == 0) {
                item { InvitationsCard(Modifier.padding(horizontal = Space.gutter).padding(top = Space.md, bottom = Space.md)) }
                item { FirstRun(onCreate = nav::newTrip) }
                item { HolidayHomeCard(nav::holidays, Modifier.padding(horizontal = Space.gutter).padding(top = Space.xl)) }
                return@LazyColumn
            }

            item { InvitationsCard(Modifier.padding(horizontal = Space.gutter).padding(top = Space.md, bottom = Space.md)) }
            item { Ledger(s, onCreate = nav::newTrip) }
            item { HolidayHomeCard(nav::holidays, Modifier.padding(horizontal = Space.gutter).padding(top = Space.md)) }

            if (s.upcoming.isNotEmpty()) {
                item {
                    SectionHeader(
                        "Coming up",
                        subtitle = if (s.upcoming.size == 1) "1 trip on the horizon" else "${s.upcoming.size} trips on the horizon",
                        actionLabel = "All trips",
                        onAction = { nav.tab(TripsRoute) },
                        modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl, bottom = Space.md),
                    )
                }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        items(s.upcoming, key = { it.trip.id }) { t ->
                            TripHeroCard(
                                t,
                                onClick = { nav.trip(t.trip.id) },
                                modifier = Modifier.fillParentMaxWidth(if (s.upcoming.size == 1) 1f else 0.86f),
                                height = 320.dp,
                            )
                        }
                    }
                }
            }

            if (s.recent.isNotEmpty()) {
                item {
                    SectionHeader(
                        "Recent journeys",
                        actionLabel = "See all",
                        onAction = { nav.tab(TripsRoute) },
                        modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl, bottom = Space.sm),
                    )
                }
                item {
                    SurfaceCard(Modifier.padding(horizontal = Space.gutter).fillMaxWidth(), contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.sm)) {
                        s.recent.forEachIndexed { i, t ->
                            if (i > 0) Hairline()
                            TripRow(t, onClick = { nav.trip(t.trip.id) })
                        }
                    }
                }
            }

            if (s.recentPhotos.isNotEmpty()) {
                item {
                    SectionHeader(
                        "Recently added memories",
                        modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl, bottom = Space.md),
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        items(s.recentPhotos, key = { it.id }) { p -> MemoryTile(p, onClick = { nav.photo(0, p.id) }) }
                    }
                }
            } else if (s.upcoming.isNotEmpty() || s.recent.isNotEmpty()) {
                item {
                    val t = (s.upcoming + s.recent).first().trip
                    SectionHeader(
                        "Memories",
                        modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xxxl),
                    )
                    EmptyState(
                        Icons.Rounded.CalendarMonth,
                        "No memories yet",
                        "Write a diary entry or add photos to ${t.name} and they will appear here.",
                        actionLabel = "Open diary",
                        onAction = { nav.trip(t.id, TripTab.DIARY) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Greeting(unread: Int, onNotifications: () -> Unit) {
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
    Text(
        "every journey, kept beautifully.",
        style = Travel.type.body,
        color = Travel.colors.inkSoft,
        modifier = Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.sm),
    )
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
 * The opening statement of the home screen: three counts divided by hairlines and the main action,
 * on a single card. Money is left to the Expenses tab; home is about the journeys.
 */
@Composable
private fun Ledger(s: HomeState, onCreate: () -> Unit) {
    val c = Travel.colors
    SurfaceCard(Modifier.padding(horizontal = Space.gutter).fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Figure(s.tripCount.toString(), if (s.tripCount == 1) "Trip" else "Trips", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
            Figure(s.placesCount.toString(), if (s.placesCount == 1) "Place" else "Places", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
            Figure(s.travelDays.toString(), if (s.travelDays == 1) "Day away" else "Days away", Modifier.weight(1f))
        }
        Hairline()
        PrimaryButton("Create new trip", onCreate, Modifier.padding(Space.lg).fillMaxWidth(), icon = Icons.Rounded.Add)
    }
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = Space.lg), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Travel.type.number.copy(fontSize = 26.sp, lineHeight = 30.sp), color = Travel.colors.ink, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Overline(label)
    }
}

@Composable
private fun FirstRun(onCreate: () -> Unit) {
    Column(Modifier.padding(horizontal = Space.gutter)) {
        Box(Modifier.fillMaxWidth().height(260.dp).clip(Shapes.lg)) {
            GradientArt("travelogue-welcome", Modifier.matchParentSize())
            BottomScrim(0.6f, 0.55f)
            Column(Modifier.align(Alignment.BottomStart).padding(Space.xl)) {
                Overline("Your travel journal", color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.height(4.dp))
                Text("begin your first story", style = Travel.type.headline, color = Color.White)
            }
        }
        Spacer(Modifier.height(Space.xl))
        Text(
            "Keep every trip in one place: plans and bookings, what you spent and who paid, where you stayed, and the moments you want to remember. Everything is saved on this phone, and syncs to your account if you sign in.",
            style = Travel.type.bodyLarge,
            color = Travel.colors.inkSoft,
        )
        Spacer(Modifier.height(Space.xl))
        PrimaryButton("Create your first trip", onCreate, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
    }
}
