package com.travelogue.app.ui.common

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.location.Here
import kotlinx.coroutines.launch

/**
 * "Use my current location", for under a location or address field: fills the field in from where
 * the phone is, so nothing has to be typed. Location is asked for the first time it is tapped.
 */
@Composable
fun UseMyLocation(onFound: (Here) -> Unit, modifier: Modifier = Modifier) {
    val c = Travel.colors
    val context = LocalContext.current
    val finder = appContainer().here
    val scope = rememberCoroutineScope()
    val found by rememberUpdatedState(onFound)
    var finding by remember { mutableStateOf(false) }

    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun find() {
        if (finding) return
        finding = true
        scope.launch {
            val here = finder.find()
            finding = false
            if (here != null) found(here) else say("Couldn't find where you are. Check that the phone's location is turned on.")
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        if (answer.values.any { it }) find() else say("Location is off for Travelogue, so this has to be typed.")
    }

    Row(
        modifier
            .clip(Shapes.sm)
            .clickable(enabled = !finding, role = Role.Button) {
                if (finder.allowed()) find()
                else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (finding) CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
            else Icon(Icons.Rounded.MyLocation, null, tint = c.accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(if (finding) "Finding where you are…" else "Use my current location", style = Travel.type.label, color = c.accent)
    }
}
