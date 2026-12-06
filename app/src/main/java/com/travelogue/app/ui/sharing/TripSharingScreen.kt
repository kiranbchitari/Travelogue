package com.travelogue.app.ui.sharing

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.db.entity.TravellerEntity
import com.travelogue.app.data.db.entity.TripEntity
import com.travelogue.app.data.sync.Account
import com.travelogue.app.data.sync.SentInvite
import com.travelogue.app.data.sync.SyncEngine
import com.travelogue.app.data.sync.TripMember
import com.travelogue.app.data.sync.TripPerson
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.account.AccountSettingsCard
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.AppLinks
import com.travelogue.app.ui.navigation.Nav
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SharingState(
    val loading: Boolean = true,
    val remoteId: String? = null,
    val people: List<TripPerson> = emptyList(),
    val invites: List<SentInvite> = emptyList(),
    val error: String? = null,
)

/** An invite link made on this visit. */
data class InviteLink(val code: String, val role: String) {
    val url get() = AppLinks.inviteUrl(code)
}

/** The name a person goes by in expense splits: their full name, or the start of their email. */
private val TripPerson.splitName: String
    get() = fullName?.trim()?.takeIf { it.isNotBlank() } ?: email?.substringBefore('@').orEmpty()

/** True when one of the trip's travellers already has this person's name (or first name), ignoring case. */
private fun TripPerson.isTraveller(travellers: List<TravellerEntity>): Boolean {
    val name = splitName.lowercase()
    if (name.isBlank()) return true
    val names = travellers.map { it.name.trim().lowercase() }.toSet()
    return name in names || name.substringBefore(' ') in names
}

class TripSharingViewModel(private val c: AppContainer, private val tripId: Long) : ViewModel() {
    val account: StateFlow<Account?> = c.accounts.account
    val trip: StateFlow<TripEntity?> = c.trips.observeTrip(tripId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val travellers: StateFlow<List<TravellerEntity>> =
        c.trips.observeTravellers(tripId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _state = MutableStateFlow(SharingState())
    val state: StateFlow<SharingState> = _state
    private val _link = MutableStateFlow<InviteLink?>(null)
    val link: StateFlow<InviteLink?> = _link
    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working
    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val message: SharedFlow<String> = _message
    private val _left = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val left: SharedFlow<Unit> = _left

    /** Called each time the screen comes into view, so it never shows who was on the trip last time. */
    fun refresh() = viewModelScope.launch {
        if (account.value == null) return@launch
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            val id = _state.value.remoteId ?: c.sharing.ensureTripOnServer(tripId)
            SharingState(loading = false, remoteId = id, people = c.sharing.people(id), invites = c.sharing.sentInvites(id))
        }.onSuccess { s -> _state.value = s }
            .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "Couldn't load who's on this trip") } }
    }

    /** Returns true when the invite was saved, so the screen can clear the field. */
    fun invite(email: String, role: String, onDone: (Boolean) -> Unit) = act(onDone) { id ->
        val clean = email.trim().lowercase()
        if (clean == account.value?.email?.lowercase()) error("That's you. Invite someone else's Google account.")
        if (_state.value.people.any { it.email.equals(clean, true) }) error("$clean is already on this trip")
        c.sharing.invite(id, clean, role)
        "Invited $clean. They'll see it after signing in to Travelogue."
    }

    fun cancel(invite: SentInvite) = act { c.sharing.cancelInvite(invite.id); "Invite to ${invite.email} cancelled" }

    fun remove(person: TripPerson) = act { id -> c.sharing.removePerson(id, person.userId); "${person.displayName} was removed from the trip" }

    fun setRole(person: TripPerson, role: String) = act { id ->
        c.sharing.setRole(id, person.userId, role)
        if (role == TripMember.ROLE_VIEWER) "${person.displayName} can now view the trip, but not change it"
        else "${person.displayName} can now edit the trip"
    }

    /** Makes a new link for [role]; the old link for that role stops working. */
    fun createLink(role: String, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        val id = _state.value.remoteId ?: return@launch
        _working.value = true
        val r = runCatching { c.sharing.createInviteLink(id, role) }
        r.onSuccess { _link.value = InviteLink(it, role) }.onFailure { _message.tryEmit(friendly(it)) }
        _working.value = false
        onDone(r.isSuccess)
    }

    fun turnOffLinks() = viewModelScope.launch {
        val id = _state.value.remoteId ?: return@launch
        _working.value = true
        runCatching { c.sharing.turnOffInviteLinks(id) }
            .onSuccess { _link.value = null; _message.tryEmit("Invite links turned off. People already on the trip stay on it.") }
            .onFailure { _message.tryEmit(friendly(it)) }
        _working.value = false
    }

    /** Adds the person as one of the trip's travellers, so expenses can be split with them. */
    fun addToSplits(person: TripPerson) = viewModelScope.launch {
        val name = person.splitName
        runCatching { c.trips.addTravellerToTrip(tripId, name) }
            .onSuccess { added -> _message.tryEmit(if (added) "$name can now share expenses" else "$name is already in the expense splits") }
            .onFailure { _message.tryEmit(it.message ?: "Couldn't add $name") }
    }

    fun leave() = viewModelScope.launch {
        val id = _state.value.remoteId ?: return@launch
        _working.value = true
        runCatching { c.sharing.leave(tripId, id) }
            .onSuccess { _message.tryEmit("You left the trip"); _left.tryEmit(Unit) }
            .onFailure { _message.tryEmit(it.message ?: "Couldn't leave the trip") }
        _working.value = false
    }

    private fun act(onDone: (Boolean) -> Unit = {}, block: suspend (String) -> String) = viewModelScope.launch {
        val id = _state.value.remoteId ?: return@launch
        _working.value = true
        val r = runCatching { block(id) }
        r.onSuccess { _message.tryEmit(it) }.onFailure { _message.tryEmit(friendly(it)) }
        _working.value = false
        onDone(r.isSuccess)
        if (r.isSuccess) refresh()
    }

    private fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("duplicate key", true) || m.contains("23505") -> "That person has already been invited"
            m.contains("row-level security", true) || m.contains("42501") -> "Only the trip's owner can do that"
            else -> m.ifBlank { "Something went wrong" }
        }
    }
}

/** Who's on a trip, inviting people by email or link, roles, and leaving a shared trip. */
@Composable
fun TripSharingScreen(nav: Nav, tripId: Long) {
    val vm = appViewModel(key = "trip-sharing-$tripId") { TripSharingViewModel(this, tripId) }
    val account by vm.account.collectAsStateWithLifecycle()
    val trip by vm.trip.collectAsStateWithLifecycle()
    val travellers by vm.travellers.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var email by rememberSaveable { mutableStateOf("") }
    var inviteRole by rememberSaveable { mutableStateOf(TripMember.ROLE_EDITOR) }
    var linkRole by rememberSaveable { mutableStateOf(TripMember.ROLE_EDITOR) }
    var removing by remember { mutableStateOf<TripPerson?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmLinksOff by remember { mutableStateOf(false) }
    val askNotifications = rememberNotificationAsk()
    // After an email invite the share sheet opens; ask about notifications once it closes.
    var askOnResume by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.message.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.left.collect { nav.leftTrip() } }
    // Reload whenever the screen is shown or comes back to the front, and when someone signs in.
    LifecycleResumeEffect(vm, account?.id) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (askOnResume) { askOnResume = false; askNotifications() }
    }

    val me = account?.id
    val myRole = s.people.firstOrNull { it.userId == me }?.role
    val isOwner = myRole == TripMember.ROLE_OWNER
    val isViewer = myRole == TripMember.ROLE_VIEWER
    val isDemo = trip?.let { !SyncEngine.isUuid(it.uuid) } == true
    val tripName = trip?.name.orEmpty()

    ScreenScaffold(title = "Share trip", subtitle = trip?.name, onBack = nav::back) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Space.gutter, end = Space.gutter,
                top = padding.calculateTopPadding() + Space.md, bottom = padding.calculateBottomPadding() + Space.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            when {
                isDemo -> item {
                    EmptyState(Icons.Rounded.Lock, "Sample trips stay on this phone", "Create your own trip to plan it together with others.")
                }
                account == null -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                        Text(
                            "Plan this trip together. Everyone on it can add places, expenses, photos and diary entries, and sees each other's changes within seconds.",
                            style = Travel.type.body, color = Travel.colors.inkSoft,
                        )
                        AccountSettingsCard()
                    }
                }
                s.loading && s.remoteId == null -> item {
                    Box(Modifier.fillMaxWidth().padding(top = Space.xxxl), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Travel.colors.accent)
                    }
                }
                s.remoteId == null -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                        Text(s.error ?: "Couldn't reach the server", style = Travel.type.body, color = Travel.colors.inkSoft)
                        SecondaryButton("Try again", { vm.refresh() }, icon = Icons.Rounded.Refresh)
                    }
                }
                else -> {
                    if (isViewer) item { ViewerNote() }
                    if (isOwner) item {
                        InviteCard(
                            email = email,
                            onEmail = { email = it },
                            role = inviteRole,
                            onRole = { inviteRole = it },
                            working = working,
                            onInvite = {
                                vm.invite(email, inviteRole) { ok ->
                                    if (ok) {
                                        askOnResume = true
                                        shareInvite(context, tripName, email.trim())
                                        email = ""
                                    }
                                }
                            },
                        )
                    }
                    if (isOwner) item {
                        InviteLinkCard(
                            link = link,
                            role = linkRole,
                            onRole = { linkRole = it },
                            working = working,
                            onCreate = { vm.createLink(linkRole) { ok -> if (ok) askNotifications() } },
                            onShare = { l -> shareInviteLink(context, tripName, l.role, l.url) },
                            onCopy = { l -> copyToClipboard(context, "Invite link", l.url) },
                            onTurnOff = { confirmLinksOff = true },
                        )
                    }
                    item { Overline("On this trip · ${s.people.size}", Modifier.padding(start = 4.dp, top = Space.sm)) }
                    item {
                        SurfaceCard(Modifier.fillMaxWidth()) {
                            s.people.forEachIndexed { i, p ->
                                if (i > 0) Hairline()
                                PersonRow(
                                    p,
                                    isMe = p.userId == me,
                                    canManage = isOwner && !p.isOwner,
                                    canAddToSplits = !isViewer && !p.isTraveller(travellers),
                                    onRole = { role -> vm.setRole(p, role) },
                                    onRemove = { removing = p },
                                    onAddToSplits = { vm.addToSplits(p) },
                                )
                            }
                        }
                    }
                    if (s.invites.isNotEmpty()) {
                        item { Overline("Invited · waiting to join", Modifier.padding(start = 4.dp, top = Space.sm)) }
                        item {
                            SurfaceCard(Modifier.fillMaxWidth()) {
                                s.invites.forEachIndexed { i, inv ->
                                    if (i > 0) Hairline()
                                    InviteRow(inv, canCancel = isOwner, onCancel = { vm.cancel(inv) }, onShare = { shareInvite(context, tripName, inv.email) })
                                }
                            }
                        }
                    }
                    if (!isOwner && s.people.isNotEmpty()) item {
                        SecondaryButton(
                            "Leave trip", { confirmLeave = true }, Modifier.fillMaxWidth().padding(top = Space.md),
                            icon = Icons.AutoMirrored.Rounded.Logout, color = Travel.colors.danger, enabled = !working,
                        )
                    }
                    item {
                        Text(
                            if (isOwner) "People you invite by email sign in with Google using that email, then accept the invite on their Home screen. " +
                                "Anyone with an invite link can join until it expires. Only you can change roles, remove people or delete the trip."
                            else "Only the trip's owner can invite or remove people. Leaving removes the trip from your phone; it stays for everyone else.",
                            style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }

    removing?.let { p ->
        ConfirmDialog(
            title = "Remove ${p.displayName}?",
            message = "They will lose access to this trip and it will disappear from their phone at the next sync.",
            confirmLabel = "Remove",
            onConfirm = { vm.remove(p); removing = null },
            onDismiss = { removing = null },
            destructive = true,
        )
    }
    if (confirmLeave) {
        ConfirmDialog(
            title = "Leave this trip?",
            message = "It will be removed from this phone. Everyone else keeps it, and the owner can invite you again.",
            confirmLabel = "Leave",
            onConfirm = { vm.leave(); confirmLeave = false },
            onDismiss = { confirmLeave = false },
            destructive = true,
        )
    }
    if (confirmLinksOff) {
        ConfirmDialog(
            title = "Turn off invite links?",
            message = "Links you've shared for this trip will stop working. People who already joined stay on the trip.",
            confirmLabel = "Turn off",
            onConfirm = { vm.turnOffLinks(); confirmLinksOff = false },
            onDismiss = { confirmLinksOff = false },
            destructive = true,
        )
    }
}

@Composable
private fun ViewerNote() {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Visibility, Travel.colors.inkSoft, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text("You can view this trip", style = Travel.type.titleSmall, color = Travel.colors.ink)
                Text(
                    "You'll see every change, but you can't edit anything. Ask the owner if you'd like to help plan.",
                    style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                )
            }
        }
    }
}

@Composable
private fun InviteCard(
    email: String,
    onEmail: (String) -> Unit,
    role: String,
    onRole: (String) -> Unit,
    working: Boolean,
    onInvite: () -> Unit,
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.GroupAdd, Travel.colors.accent, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text("Invite a fellow traveller", style = Travel.type.titleSmall, color = Travel.colors.ink)
                Text("Use the email of their Google account", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
            }
        }
        Spacer(Modifier.height(Space.md))
        FormField(
            label = "Email",
            value = email,
            onValueChange = onEmail,
            placeholder = "name@gmail.com",
            keyboardType = KeyboardType.Email,
            capitalization = KeyboardCapitalization.None,
            leadingIcon = Icons.Rounded.AlternateEmail,
        )
        Spacer(Modifier.height(Space.md))
        RoleChoice(role, onRole)
        Spacer(Modifier.height(Space.md))
        PrimaryButton(
            "Send invite", onInvite, Modifier.fillMaxWidth(),
            icon = Icons.AutoMirrored.Rounded.Send, enabled = email.contains('@') && !working, loading = working,
        )
    }
}

@Composable
private fun InviteLinkCard(
    link: InviteLink?,
    role: String,
    onRole: (String) -> Unit,
    working: Boolean,
    onCreate: () -> Unit,
    onShare: (InviteLink) -> Unit,
    onCopy: (InviteLink) -> Unit,
    onTurnOff: () -> Unit,
) {
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Link, Travel.colors.accent, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text("Invite with a link", style = Travel.type.titleSmall, color = Travel.colors.ink)
                Text("Anyone with the link can join for 14 days", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
            }
        }
        Spacer(Modifier.height(Space.md))
        RoleChoice(role, onRole)
        if (link != null) {
            Spacer(Modifier.height(Space.lg))
            val qr = remember(link.url) { runCatching { qrCode(link.url) }.getOrNull() }
            if (qr != null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        qr, "QR code for the invite link",
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(200.dp).clip(Shapes.md).background(Color.White).padding(Space.sm),
                    )
                }
                Spacer(Modifier.height(Space.sm))
            }
            Text(
                "${roleLabel(link.role)} link · scan it, or share it",
                style = Travel.type.bodySmall, color = Travel.colors.inkSoft,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Text(
                link.url, style = Travel.type.bodySmall, color = Travel.colors.inkFaint, maxLines = 1,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                PrimaryButton("Share", { onShare(link) }, Modifier.weight(1f), icon = Icons.Rounded.Share)
                SecondaryButton("Copy", { onCopy(link) }, Modifier.weight(1f), icon = Icons.Rounded.ContentCopy)
            }
        }
        Spacer(Modifier.height(Space.md))
        val makeLabel = when {
            link == null -> "Create link"
            link.role != role -> "Create a ${roleLabel(role).lowercase()} link"
            else -> "Make a new link"
        }
        if (link == null) {
            PrimaryButton(makeLabel, onCreate, Modifier.fillMaxWidth(), icon = Icons.Rounded.AddLink, enabled = !working, loading = working)
        } else {
            SecondaryButton(makeLabel, onCreate, Modifier.fillMaxWidth(), icon = Icons.Rounded.AddLink, enabled = !working)
        }
        Spacer(Modifier.height(Space.sm))
        Text(
            "A new link replaces the old one for that role.",
            style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
        )
        Text(
            "Turn off links",
            style = Travel.type.label, color = Travel.colors.danger,
            modifier = Modifier.padding(top = Space.sm).clip(Shapes.xs).clickable(enabled = !working, onClick = onTurnOff).padding(vertical = Space.xs),
        )
    }
}

@Composable
private fun PersonRow(
    p: TripPerson,
    isMe: Boolean,
    canManage: Boolean,
    canAddToSplits: Boolean,
    onRole: (String) -> Unit,
    onRemove: () -> Unit,
    onAddToSplits: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        InitialAvatar(p.displayName.ifBlank { "?" }, size = 40.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(p.displayName + if (isMe) " (you)" else "", style = Travel.type.titleSmall, color = Travel.colors.ink)
            Text(
                listOfNotNull(roleLabel(p.role), p.email?.takeIf { it != p.displayName }).joinToString(" · "),
                style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
            )
            if (canAddToSplits) {
                Row(
                    Modifier.padding(top = Space.xs).clip(Shapes.xs).clickable(onClick = onAddToSplits).padding(vertical = Space.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = Travel.colors.accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(Space.xs))
                    Text("Add to expense splits", style = Travel.type.label, color = Travel.colors.accent)
                }
            }
        }
        if (canManage) PersonMenu(p, onRole, onRemove)
    }
}

/** The owner's menu on someone's row: switch between editing and viewing, or remove them. */
@Composable
private fun PersonMenu(p: TripPerson, onRole: (String) -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Options for ${p.displayName}", tint = Travel.colors.inkFaint) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Travel.colors.cardHigh, shape = Shapes.md) {
            listOf(TripMember.ROLE_EDITOR to Icons.Rounded.Edit, TripMember.ROLE_VIEWER to Icons.Rounded.Visibility).forEach { (role, icon) ->
                val current = p.role == role
                DropdownMenuItem(
                    text = { Text(roleLabel(role), style = Travel.type.body, color = Travel.colors.ink) },
                    leadingIcon = { Icon(icon, null, tint = Travel.colors.inkSoft) },
                    trailingIcon = if (current) ({ Icon(Icons.Rounded.Check, "Current", tint = Travel.colors.accent) }) else null,
                    onClick = { open = false; if (!current) onRole(role) },
                )
            }
            DropdownMenuItem(
                text = { Text("Remove from trip", style = Travel.type.body, color = Travel.colors.danger) },
                leadingIcon = { Icon(Icons.Rounded.PersonRemove, null, tint = Travel.colors.danger) },
                onClick = { open = false; onRemove() },
            )
        }
    }
}

@Composable
private fun InviteRow(inv: SentInvite, canCancel: Boolean, onCancel: () -> Unit, onShare: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(Icons.Rounded.MailOutline, Travel.colors.inkSoft, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(inv.email, style = Travel.type.body, color = Travel.colors.ink)
            Text(roleLabel(inv.role), style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
        IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Send the invite again", tint = Travel.colors.inkFaint) }
        if (canCancel) IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Cancel invite to ${inv.email}", tint = Travel.colors.inkFaint) }
    }
}

/** Lets the owner tell the person through any app; the invite itself is already waiting in their account. */
private fun shareInvite(context: android.content.Context, tripName: String, email: String) {
    val text = "I've invited you to plan \"$tripName\" with me on Travelogue. Install the app, sign in with Google as $email, " +
        "and accept the invite on the Home screen.\nhttps://play.google.com/store/apps/details?id=com.travelogue.app"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Let them know").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
