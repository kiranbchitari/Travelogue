package com.travelogue.app.ui.account

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.sync.Account
import com.travelogue.app.data.sync.ReceivedInvite
import com.travelogue.app.data.sync.SignInCancelled
import com.travelogue.app.data.sync.SyncStatus
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.AppLink
import com.travelogue.app.ui.navigation.AppLinks
import com.travelogue.app.ui.sharing.rememberNotificationAsk
import com.travelogue.app.ui.sharing.roleLabel
import com.travelogue.app.data.sync.TripMember
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// Invitations on the home screen
// ---------------------------------------------------------------------------------------------

class InvitesViewModel(private val c: AppContainer) : ViewModel() {
    private val _invites = MutableStateFlow<List<ReceivedInvite>>(emptyList())
    val invites: StateFlow<List<ReceivedInvite>> = _invites
    private val _working = MutableStateFlow<String?>(null)
    val working: StateFlow<String?> = _working
    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val message: SharedFlow<String> = _message

    init {
        // Check on sign-in and after each sync (an invitation arriving is a realtime change too).
        viewModelScope.launch {
            combine(c.accounts.account, c.sync.status.map { it.lastSyncedAt }.distinctUntilChanged()) { a, _ -> a }
                .collect { a -> if (a == null) _invites.value = emptyList() else refresh() }
        }
    }

    private suspend fun refresh() {
        runCatching { c.sharing.myInvites() }.onSuccess { _invites.value = it }
    }

    private val _joined = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Fires after a successful join, to ask for the notification permission. */
    val joined: SharedFlow<Unit> = _joined

    fun accept(invite: ReceivedInvite) = viewModelScope.launch {
        _working.value = invite.id
        runCatching { c.sharing.accept(invite) }
            .onSuccess { id ->
                _joined.tryEmit(Unit)
                if (id != null) {
                    _message.tryEmit("Welcome to ${invite.tripName}!")
                    AppLinks.open(AppLink.OpenTrip(id))
                } else {
                    _message.tryEmit("You joined ${invite.tripName}. It will show up once your phone has synced.")
                }
            }
            .onFailure { _message.tryEmit(it.message ?: "Couldn't join the trip") }
        refresh()
        _working.value = null
    }

    fun decline(invite: ReceivedInvite) = viewModelScope.launch {
        _working.value = invite.id
        runCatching { c.sharing.decline(invite) }
        refresh()
        _working.value = null
    }
}

/** "Priya invited you to Goa 2026": join or decline, right on the home screen. */
@Composable
fun InvitationsCard(modifier: Modifier = Modifier) {
    val vm = appViewModel { InvitesViewModel(this) }
    val invites by vm.invites.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askNotifications = rememberNotificationAsk()
    LaunchedEffect(Unit) { vm.message.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.joined.collect { askNotifications() } }
    if (invites.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.md)) {
        invites.forEach { inv ->
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.GroupAdd, Travel.colors.accent, size = 44.dp, iconSize = 22.dp)
                    Spacer(Modifier.width(Space.md))
                    Column(Modifier.weight(1f)) {
                        Text("${inv.inviter} invited you", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                        Text(inv.tripName, style = Travel.type.titleSmall, color = Travel.colors.ink)
                        val dates = runCatching {
                            Fmt.dateRange(java.time.LocalDate.parse(inv.startDate), java.time.LocalDate.parse(inv.endDate))
                        }.getOrNull()
                        listOfNotNull(inv.destination.takeIf { it.isNotBlank() }, dates).joinToString(" · ").takeIf { it.isNotBlank() }?.let {
                            Text(it, style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                        }
                    }
                    if (inv.role == TripMember.ROLE_VIEWER) Tag(roleLabel(inv.role), color = Travel.colors.inkSoft)
                }
                Spacer(Modifier.height(Space.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    SecondaryButton("Decline", { vm.decline(inv) }, Modifier.weight(1f), enabled = working == null)
                    PrimaryButton("Join trip", { vm.accept(inv) }, Modifier.weight(1f), loading = working == inv.id, enabled = working == null)
                }
            }
        }
    }
}
