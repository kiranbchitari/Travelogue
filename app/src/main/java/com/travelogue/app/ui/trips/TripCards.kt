package com.travelogue.app.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.db.entity.ExpenseCategoryEntity
import com.travelogue.app.data.db.entity.ExpenseEntity
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.db.entity.TripPhotoEntity
import com.travelogue.app.data.sync.TripMember
import com.travelogue.app.domain.coverFrame
import com.travelogue.app.ui.common.appContainer
import com.travelogue.app.ui.trips.members.MemberAvatars

/** Translucent label that sits on top of a photo. */
@Composable
fun PhotoTag(text: String, modifier: Modifier = Modifier, dot: Color? = null) {
    Row(
        modifier.clip(Shapes.xs).background(Color.Black.copy(alpha = 0.46f)).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(text.uppercase(), style = Travel.type.overline.copy(letterSpacing = 0.1.em), color = Color.White, maxLines = 1)
    }
}

/**
 * Large image card for a trip: cover photo (or generated art), scrim, title block, and budget usage.
 */
@Composable
fun TripHeroCard(
    summary: TripSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 260.dp,
    showPhase: Boolean = true,
) {
    val trip = summary.trip
    val c = Travel.colors
    val members = rememberTripMembers(trip.id)
    val unseen = rememberUnseenActivity(trip.id)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .pressable(onClick)
            .shadow(if (c.isDark) 0.dp else 14.dp, Shapes.lg, ambientColor = Color(0x1A000000), spotColor = Color(0x33000000))
            .clip(Shapes.lg),
    ) {
        CoverImage(trip.coverPath, trip.coverFrame, Modifier.matchParentSize(), contentDescription = trip.name, fallbackSeed = trip.uuid)
        BottomScrim(0.8f, 0.88f)
        Row(Modifier.align(Alignment.TopStart).padding(Space.lg), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            if (showPhase) PhotoTag(trip.phaseLabel(), dot = trip.status.color())
            if (trip.archived) PhotoTag("Archived")
            if (unseen > 0) NewPhotoTag(unseen)
        }
        if (members.size >= 2) {
            MemberAvatars(members, Modifier.align(Alignment.TopEnd).padding(Space.lg), size = 28.dp, ring = Color.White.copy(alpha = 0.9f))
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.xl)) {
            Text(
                listOf(trip.destination, trip.country).filter { it.isNotBlank() }.joinToString(" · ").uppercase(),
                style = Travel.type.overline,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(trip.name, style = Travel.type.headline, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarMonth, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "${Fmt.dateRange(trip.startDate, trip.endDate)} · ${Fmt.days(trip.days)}",
                    style = Travel.type.bodySmall,
                    color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(Fmt.money(summary.total, trip.currency, compact = true), style = Travel.type.numberSmall, color = Color.White)
            }
            if (trip.budget > 0) {
                Spacer(Modifier.height(Space.md))
                ProgressBar(
                    (summary.total / trip.budget).toFloat(),
                    color = Color.White,
                    track = Color.White.copy(alpha = 0.25f),
                    height = 3.dp,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "of ${Fmt.money(trip.budget, trip.currency, compact = true)} budget",
                    style = Travel.type.bodySmall,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }
        }
    }
}

/** Compact trip row with a thumbnail, used for "recent trips". */
@Composable
fun TripRow(summary: TripSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val trip = summary.trip
    val members = rememberTripMembers(trip.id)
    val unseen = rememberUnseenActivity(trip.id)
    Row(
        modifier.fillMaxWidth().clip(Shapes.md).clickable(onClick = onClick).padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(trip.coverPath, trip.coverFrame, Modifier.size(width = 68.dp, height = 84.dp).clip(Shapes.sm), fallbackSeed = trip.uuid)
        Spacer(Modifier.width(Space.lg))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    trip.name, style = Travel.type.title.copy(fontSize = 18.sp), color = Travel.colors.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (unseen > 0) {
                    Spacer(Modifier.width(Space.sm))
                    NewBadge(unseen)
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Place, null, tint = Travel.colors.inkFaint, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    listOf(trip.destination, trip.country).filter { it.isNotBlank() }.joinToString(", "),
                    style = Travel.type.body,
                    color = Travel.colors.inkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.dateRange(trip.startDate, trip.endDate), style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                if (members.size >= 2) {
                    Spacer(Modifier.width(Space.sm))
                    MemberAvatars(members, size = 20.dp, ring = Travel.colors.background)
                }
            }
        }
        Spacer(Modifier.width(Space.md))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.money(summary.total, trip.currency, compact = true), style = Travel.type.numberSmall, color = Travel.colors.ink)
            Text(Fmt.days(trip.days), style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
    }
}

/** The people on a trip (empty unless it's been synced), for the shared-trip avatars on cards. */
@Composable
internal fun rememberTripMembers(tripId: Long): List<TripMember> {
    val byTrip by appContainer().sharing.membersByTrip.collectAsStateWithLifecycle()
    return byTrip[tripId].orEmpty()
}

/** How many things other people added to the trip since it was last opened. */
@Composable
internal fun rememberUnseenActivity(tripId: Long): Int {
    val unseen by appContainer().sharing.unseenActivity.collectAsStateWithLifecycle()
    return unseen[tripId] ?: 0
}

private fun newLabel(n: Int) = if (n > 99) "99+ new" else "$n new"

/** "3 NEW" on a cover photo: solid white so it stands out from the other tags on any picture. */
@Composable
internal fun NewPhotoTag(n: Int) {
    Text(
        newLabel(n).uppercase(),
        style = Travel.type.overline.copy(letterSpacing = 0.1.em),
        color = Color(0xFF1B1B1B),
        maxLines = 1,
        modifier = Modifier.clip(Shapes.xs).background(Color.White).padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

/** A small accent pill: "3 new". */
@Composable
private fun NewBadge(n: Int) {
    Text(
        newLabel(n),
        style = Travel.type.label,
        color = Travel.colors.onAccent,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(Travel.colors.accent).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** One expense line: category badge, title, subtitle and amount. */
@Composable
fun ExpenseLineRow(
    expense: ExpenseEntity,
    category: ExpenseCategoryEntity?,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().clip(Shapes.sm).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(category.icon(), category.colorValue(), size = 40.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(expense.title, style = Travel.type.titleSmall, color = Travel.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = Travel.type.bodySmall, color = Travel.colors.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Space.md))
        Text(Fmt.money(expense.amount, expense.currency), style = Travel.type.numberSmall.copy(fontSize = 16.sp), color = Travel.colors.ink)
    }
}

/** Portrait photo tile for horizontal memory strips. */
@Composable
fun MemoryTile(photo: TripPhotoEntity, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 128.dp, height: Dp = 164.dp) {
    Box(modifier.size(width, height).pressable(onClick).clip(Shapes.md)) {
        PhotoImage(photo.relativePath, Modifier.matchParentSize(), contentDescription = photo.caption.ifBlank { null })
        if (photo.caption.isNotBlank()) {
            BottomScrim(0.5f, 0.6f)
            Text(
                photo.caption,
                style = Travel.type.bodySmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(Space.sm),
            )
        }
    }
}
