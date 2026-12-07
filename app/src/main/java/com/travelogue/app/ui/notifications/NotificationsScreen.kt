package com.travelogue.app.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.sync.ActivityEntry
import com.travelogue.app.data.sync.TripMember
import com.travelogue.app.data.sync.TripNotice
import com.travelogue.app.data.sync.describeActivity
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.account.InvitationsCard
import com.travelogue.app.ui.account.InvitesViewModel
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.home.NoticeCard
import com.travelogue.app.ui.navigation.Nav
import com.travelogue.app.ui.status.rememberNow
import com.travelogue.app.ui.trips.members.MemberAvatar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One line of the list: what someone did, on which trip, and whether it has been looked at. */
data class NotificationItem(
    val entry: ActivityEntry,
    val tripName: String,
    /** The person, when they are still on the trip (for their photo). */
    val member: TripMember?,
    val unread: Boolean,
)

/**
 * What other people did on the trips this phone shares, newest first. Trips that are no longer on
 * the phone are left out, since there is nothing to open. A line is unread until it is opened here,
 * or its trip is opened from Home or Trips; the "3 new" badges on trip cards count the same lines.
 */
fun AppContainer.notificationItems(): Flow<List<NotificationItem>> =
    combine(sharing.allActivity, sharing.activitySeen, sharing.activityRead, trips.observeTrips(), sharing.membersByTrip) { activity, seen, read, trips, members ->
        val names = trips.associate { it.id to it.name }
        activity.take(MAX_SHOWN).mapNotNull { e ->
            val name = names[e.tripId] ?: return@mapNotNull null
            NotificationItem(e, name, members[e.tripId]?.firstOrNull { it.userId == e.userId }, unread = sharing.isActivityUnread(e, seen, read))
        }
    }

private const val MAX_SHOWN = 100

class NotificationsViewModel(private val c: AppContainer) : ViewModel() {
    /** Null until the first read, so the empty state doesn't flash. */
    val items: StateFlow<List<NotificationItem>?> = c.notificationItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val notices: StateFlow<List<TripNotice>> = c.sharing.notices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun dismissNotice(id: String) = viewModelScope.launch { c.sharing.dismissNotice(id) }

    fun markAllRead() = viewModelScope.launch { c.sharing.markAllActivitySeen() }

    /** Called as a line is opened: that line is read, the others stay new. */
    fun opened(e: ActivityEntry) {
        c.appScope.launch { c.sharing.markActivityRead(e) }
    }
}

/**
 * Everything that is waiting for the user in one place: invitations to answer, trips that went away,
 * and what fellow travellers added. Tapping a line opens the page it is about.
 */
@Composable
fun NotificationsScreen(nav: Nav) {
    val vm = appViewModel { NotificationsViewModel(this) }
    val loaded by vm.items.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    val invites by appViewModel { InvitesViewModel(this) }.invites.collectAsStateWithLifecycle()
    val now = rememberNow()
    val items = loaded.orEmpty()
    val fresh = items.filter { it.unread }
    val earlier = items.filterNot { it.unread }

    ScreenScaffold(
        title = "Notifications",
        onBack = nav::back,
        subtitle = if (fresh.isNotEmpty()) "${fresh.size} new" else null,
        actions = {
            if (fresh.isNotEmpty()) {
                TextButton(onClick = vm::markAllRead) { Text("Mark all read", style = Travel.type.label, color = Travel.colors.ink) }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + Space.sm, bottom = padding.calculateBottomPadding() + Space.xxxl),
        ) {
            item(key = "invites") { InvitationsCard(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md)) }
            items(notices, key = { "notice-${it.id}" }) { n ->
                NoticeCard(n, onDismiss = { vm.dismissNotice(n.id) }, Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.md).animateItem())
            }

            if (loaded != null && items.isEmpty() && notices.isEmpty() && invites.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        Icons.Rounded.NotificationsNone,
                        "Nothing new yet",
                        "When someone invites you to a trip, or adds photos, places or expenses to one you share, it shows up here.",
                    )
                }
            }

            section("New", fresh, now) { vm.opened(it); nav.openActivity(it) }
            section(if (fresh.isEmpty()) "Recent" else "Earlier", earlier, now) { vm.opened(it); nav.openActivity(it) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, items: List<NotificationItem>, now: Long, onOpen: (ActivityEntry) -> Unit) {
    if (items.isEmpty()) return
    item(key = "header-$title") {
        SectionHeader(title, modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.lg, bottom = Space.sm))
    }
    item(key = "list-$title") {
        SurfaceCard(Modifier.padding(horizontal = Space.gutter).fillMaxWidth(), contentPadding = PaddingValues(vertical = Space.xs)) {
            items.forEachIndexed { i, item ->
                if (i > 0) Hairline(Modifier.padding(horizontal = Space.lg))
                NotificationLine(item, now) { onOpen(item.entry) }
            }
        }
    }
}

/** "Priya added 3 photos" over "Goa trip · 2 hours ago", with a dot while it is unread. */
@Composable
private fun NotificationLine(item: NotificationItem, now: Long, onClick: () -> Unit) {
    val e = item.entry
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Space.lg, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.member != null) MemberAvatar(item.member, size = 38.dp) else InitialAvatar(e.name, size = 38.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(
                describeActivity(e.name, mapOf(e.table to e.count)),
                style = if (item.unread) Travel.type.titleSmall else Travel.type.body,
                color = Travel.colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${item.tripName} · ${Fmt.ago(e.at, now)}",
                style = Travel.type.bodySmall,
                color = Travel.colors.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Space.sm))
        if (item.unread) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Travel.colors.gold).semantics { contentDescription = "New" })
        } else {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Travel.colors.inkFaint, modifier = Modifier.size(18.dp))
        }
    }
}
