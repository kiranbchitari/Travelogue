package com.travelogue.app.ui.sharing

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.sync.Account
import com.travelogue.app.data.sync.InviteLinkInfo
import com.travelogue.app.data.sync.TripMember
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.account.AccountSettingsCard
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.Nav
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class JoinState(
    val loading: Boolean = false,
    val info: InviteLinkInfo? = null,
    /** The link expired or the owner turned it off. */
    val gone: Boolean = false,
    /** Couldn't reach the server. */
    val error: String? = null,
)

/** Where to go once joined, and what to say. */
data class Joined(val tripId: Long, val message: String)

class JoinTripViewModel(private val c: AppContainer, private val code: String) : ViewModel() {
    val account: StateFlow<Account?> = c.accounts.account
    /** True while the saved sign-in is still loading at start-up. */
    val accountLoading: StateFlow<Boolean> = c.accounts.loading

    private val _state = MutableStateFlow(JoinState())
    val state: StateFlow<JoinState> = _state
    private val _joining = MutableStateFlow(false)
    val joining: StateFlow<Boolean> = _joining
    private val _joined = MutableSharedFlow<Joined>(extraBufferCapacity = 1)
    val joined: SharedFlow<Joined> = _joined
    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val message: SharedFlow<String> = _message
    private val _done = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Joined, but the trip hasn't reached this phone yet: close the screen. */
    val done: SharedFlow<Unit> = _done

    fun load() = viewModelScope.launch {
        if (account.value == null) return@launch
        _state.update { it.copy(loading = true, error = null) }
        runCatching { c.sharing.inviteLinkInfo(code) }
            .onSuccess { info -> _state.value = JoinState(info = info, gone = info == null) }
            .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "Couldn't reach the server") } }
    }

    fun join() = viewModelScope.launch {
        val info = _state.value.info ?: return@launch
        if (info.alreadyMember) return@launch openExisting(info)
        _joining.value = true
        runCatching { c.sharing.joinByLink(code) }
            .onSuccess { id ->
                if (id != null) _joined.tryEmit(Joined(id, "Welcome to ${info.tripName}!"))
                else {
                    _message.tryEmit("You joined ${info.tripName}. It will show up once your phone has synced.")
                    _done.tryEmit(Unit)
                }
            }
            .onFailure { e ->
                val m = e.message.orEmpty()
                if (m.contains("expired", true) || m.contains("turned off", true)) _state.update { it.copy(gone = true, info = null) }
                else _message.tryEmit(m.ifBlank { "Couldn't join the trip. Check your connection and try again." })
            }
        _joining.value = false
    }

    /** Already on the trip: just open it, syncing first if it isn't on this phone yet. */
    private suspend fun openExisting(info: InviteLinkInfo) {
        _joining.value = true
        val id = c.sharing.localTripId(info.tripId) ?: run { c.sync.syncNow(); c.sharing.localTripId(info.tripId) }
        if (id != null) _joined.tryEmit(Joined(id, "You're already on ${info.tripName}"))
        else _message.tryEmit("${info.tripName} hasn't reached this phone yet. Try again in a moment.")
        _joining.value = false
    }
}

/** Opened from an invite link: shows the trip, then joins it. */
@Composable
fun JoinTripScreen(nav: Nav, code: String) {
    val vm = appViewModel(key = "join-trip-$code") { JoinTripViewModel(this, code) }
    val account by vm.account.collectAsStateWithLifecycle()
    val accountLoading by vm.accountLoading.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    val joining by vm.joining.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askNotifications = rememberNotificationAsk()

    LaunchedEffect(Unit) { vm.message.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) {
        vm.joined.collect {
            Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
            askNotifications()
            nav.replaceJoinWithTrip(it.tripId)
        }
    }
    LaunchedEffect(Unit) { vm.done.collect { askNotifications(); nav.back() } }
    // Load once signed in (the server only answers signed-in people).
    LaunchedEffect(account?.id) { vm.load() }

    ScreenScaffold(title = "Join a trip", onBack = nav::back) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = Space.gutter, end = Space.gutter, top = padding.calculateTopPadding() + Space.md, bottom = padding.calculateBottomPadding() + Space.xxl),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            when {
                account == null && accountLoading -> Box(Modifier.fillMaxWidth().padding(top = Space.xxxl), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Travel.colors.accent)
                }
                account == null -> {
                    Text(
                        "You've been invited to a trip. Sign in with Google first, then you can see it and join.",
                        style = Travel.type.body, color = Travel.colors.inkSoft,
                    )
                    AccountSettingsCard()
                }
                s.gone -> EmptyState(
                    Icons.Rounded.LinkOff,
                    "This link no longer works",
                    "Invite links last 14 days, and the owner can turn them off. Ask them to send you a new one.",
                    actionLabel = "Go back",
                    onAction = nav::back,
                )
                s.info != null -> TripInvite(s.info!!, joining, onJoin = { vm.join() }, onNotNow = nav::back)
                s.error != null -> {
                    Text("Couldn't load the invite. Check your connection and try again.", style = Travel.type.body, color = Travel.colors.inkSoft)
                    SecondaryButton("Try again", { vm.load() }, icon = Icons.Rounded.Refresh)
                }
                else -> Box(Modifier.fillMaxWidth().padding(top = Space.xxxl), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Travel.colors.accent)
                }
            }
        }
    }
}

@Composable
private fun TripInvite(info: InviteLinkInfo, joining: Boolean, onJoin: () -> Unit, onNotNow: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Luggage, Travel.colors.accent, size = 48.dp, iconSize = 24.dp)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                info.invitedByName?.takeIf { it.isNotBlank() }?.let {
                    Text("$it invited you to", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                }
                Text(info.tripName, style = Travel.type.title, color = Travel.colors.ink)
                val dates = runCatching {
                    Fmt.dateRange(java.time.LocalDate.parse(info.startDate), java.time.LocalDate.parse(info.endDate))
                }.getOrNull()
                listOfNotNull(info.destination.takeIf { it.isNotBlank() }, dates).joinToString(" · ").takeIf { it.isNotBlank() }?.let {
                    Text(it, style = Travel.type.bodySmall, color = Travel.colors.inkSoft)
                }
            }
        }
        Spacer(Modifier.height(Space.lg))
        Hairline()
        Spacer(Modifier.height(Space.lg))
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                if (info.role == TripMember.ROLE_VIEWER) Icons.Rounded.Visibility else Icons.Rounded.Edit, null,
                tint = Travel.colors.inkSoft, modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text(roleLabel(info.role), style = Travel.type.titleSmall, color = Travel.colors.ink)
                Text(roleMeaning(info.role), style = Travel.type.bodySmall, color = Travel.colors.inkSoft)
            }
        }
    }
    if (info.alreadyMember) {
        Text("Good news: you're already on this trip.", style = Travel.type.body, color = Travel.colors.inkSoft, modifier = Modifier.padding(horizontal = 4.dp))
        PrimaryButton("Open trip", onJoin, Modifier.fillMaxWidth(), icon = Icons.Rounded.Luggage, loading = joining, enabled = !joining)
    } else {
        PrimaryButton("Join trip", onJoin, Modifier.fillMaxWidth(), icon = Icons.Rounded.GroupAdd, loading = joining, enabled = !joining)
        SecondaryButton("Not now", onNotNow, Modifier.fillMaxWidth(), enabled = !joining)
    }
}
