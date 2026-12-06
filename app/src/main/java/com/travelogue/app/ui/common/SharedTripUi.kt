package com.travelogue.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.sync.LastEdit

/** Sync table names, as [com.travelogue.app.data.sync.CollaborationRepository] expects them. */
object SharedTables {
    const val PLACES = "places"
    const val DIARY = "diary_entries"
    const val EXPENSES = "expenses"
    const val HOTELS = "hotels"
    const val BOOKINGS = "bookings"
    const val ACTIVITIES = "itinerary_activities"
    const val CONTACTS = "contacts"
}

/** Local key -> first name of whoever else added the row. Empty unless the trip is shared. */
@Composable
fun rememberAddedBy(table: String, tripId: Long): Map<String, String> {
    val c = appContainer()
    val flow = remember(table, tripId) { c.sharing.addedBy(table, tripId) }
    val map by flow.collectAsStateWithLifecycle(emptyMap())
    return map
}

/** False only when the signed-in user is a viewer of the trip. */
@Composable
fun rememberCanEdit(tripId: Long): Boolean {
    val c = appContainer()
    val flow = remember(tripId) { c.sharing.canEdit(tripId) }
    val can by flow.collectAsStateWithLifecycle(true)
    return can
}

/** Who else last changed this row, or null. [id] 0 means a new row. */
@Composable
fun rememberLastEdit(table: String, id: Long): LastEdit? {
    val c = appContainer()
    val edit by produceState<LastEdit?>(null, table, id) {
        value = if (id == 0L) null else runCatching { c.sharing.lastEdit(table, id.toString()) }.getOrNull()
    }
    return edit
}

/** A quiet "Added by Priya" line. */
@Composable
fun AddedByLabel(name: String, modifier: Modifier = Modifier) {
    val c = Travel.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.PersonOutline, null, tint = c.inkFaint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(Space.xs))
        Text("Added by $name", style = Travel.type.bodySmall, color = c.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A slim note at the top of an editor when someone else changed the row. Shows nothing otherwise. */
@Composable
fun EditedByBanner(edit: LastEdit?, modifier: Modifier = Modifier) {
    if (edit == null) return
    val c = Travel.colors
    val now = remember(edit) { System.currentTimeMillis() }
    val at = edit.at.toEpochMilli()
    val recent = now - at < 10 * 60_000L
    Row(
        modifier.fillMaxWidth().clip(Shapes.md).background(if (recent) c.goldSoft else c.backgroundDeep).padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.EditNote, null, tint = if (recent) c.gold else c.inkSoft, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.sm))
        Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
            Text("${edit.name} edited this ${Fmt.ago(at, now)}", style = Travel.type.bodySmall, color = c.ink)
            if (recent) Text("Saving will replace their changes.", style = Travel.type.bodySmall, color = c.inkSoft)
        }
    }
}

/** Shown in an editor opened from a trip the user can only view. */
@Composable
fun ViewOnlyBanner(modifier: Modifier = Modifier) {
    val c = Travel.colors
    Row(
        modifier.fillMaxWidth().clip(Shapes.md).background(c.backgroundDeep).padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Visibility, null, tint = c.inkSoft, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.sm))
        Text("You can view this trip, but not change it.", style = Travel.type.bodySmall, color = c.ink)
    }
}
