package com.travelogue.app.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.domain.TripRoute

/** Credit the map's makers ask for; shown small over every map. */
internal const val MAP_CREDIT = "© OpenMapTiles © OpenStreetMap"

/**
 * The trip's route as a card: a picture of the map that opens the full, movable map when tapped.
 * Shown at the top of the trip's story once at least one visited place has a position.
 */
@Composable
fun RouteCard(route: TripRoute, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Travel.colors
    Box(
        modifier
            .fillMaxWidth()
            .height(232.dp)
            .clip(Shapes.lg)
            .background(c.backgroundDeep)
            .border(1.dp, c.line, Shapes.lg),
    ) {
        RouteMap(route, Modifier.fillMaxSize(), insets = MapInsets(left = 44, top = 44, right = 44, bottom = 56))
        // The map underneath is a picture here; the whole card is the button.
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Open the route map", role = Role.Button, onClick = onOpen))
        Text(
            RouteText.summary(route),
            style = Travel.type.label,
            color = c.accent,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
                .shadow(4.dp, Shapes.pill)
                .background(c.card, Shapes.pill)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
        Box(
            Modifier.align(Alignment.TopEnd).padding(12.dp).size(36.dp).shadow(4.dp, CircleShape).background(c.card, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.OpenInFull, null, tint = c.ink, modifier = Modifier.size(16.dp)) }
        MapCredit(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 8.dp))
    }
}

@Composable
internal fun MapCredit(modifier: Modifier = Modifier) {
    val c = Travel.colors
    Text(
        MAP_CREDIT,
        style = Travel.type.bodySmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
        color = c.inkSoft,
        modifier = modifier.background(if (c.isDark) Color.Black.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.6f), Shapes.pill).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
