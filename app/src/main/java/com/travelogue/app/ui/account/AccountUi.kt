package com.travelogue.app.ui.account

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.travelogue.app.data.sync.Account
import com.travelogue.app.data.sync.ReceivedInvite
import com.travelogue.app.data.sync.SignInCancelled
import com.travelogue.app.data.sync.SyncStatus
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.trips.members.PersonAvatar
import com.travelogue.app.ui.status.SyncSummary
import com.travelogue.app.ui.status.icon
import com.travelogue.app.ui.status.syncSummary
import com.travelogue.app.ui.status.tint
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AccountViewModel(private val c: AppContainer) : ViewModel() {
    val account: StateFlow<Account?> = c.accounts.account
    val profile = c.profiles.profile
    val status: StateFlow<SyncStatus> = c.sync.status

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy
    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val message: SharedFlow<String> = _message

    /** Ticks every 30 s so "synced 2 min ago" stays true. */
    val now: StateFlow<Long> = flow { while (currentCoroutineContext().isActive) { emit(System.currentTimeMillis()); delay(30_000) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), System.currentTimeMillis())

    fun signIn(activity: Activity) = viewModelScope.launch {
        _busy.value = "Signing in…"
        runCatching { c.accounts.signInWithGoogle(activity) }
            .onSuccess { _message.tryEmit("Signed in. Your trips are syncing.") }
            .onFailure { if (it !is SignInCancelled) _message.tryEmit(it.message ?: "Couldn't sign in") }
        _busy.value = null
    }

    /** Trips the user owns that other people are on; deleting the account deletes them for everyone. */
    suspend fun ownedSharedTrips(): List<String> = runCatching { c.sharing.ownedSharedTripNames() }.getOrDefault(emptyList())

    fun syncNow() = viewModelScope.launch {
        c.sync.syncNow().onFailure { _message.tryEmit(c.sync.status.value.error ?: (it.message ?: "Couldn't sync")) }
    }

    fun signOut() = viewModelScope.launch {
        c.accounts.signOut()
        _message.tryEmit("Signed out. Your trips stay on this phone.")
    }

    fun deleteAccount() = viewModelScope.launch {
        _busy.value = "Deleting your account…"
        runCatching {
            c.profiles.deletePhotos()
            c.sharing.deleteAccount()
        }
            .onSuccess { _message.tryEmit("Account deleted. Your trips are still on this phone.") }
            .onFailure { _message.tryEmit("Couldn't delete the account: ${it.message}") }
        _busy.value = null
    }
}

/**
 * Who is signed in, how sync is doing, and account actions; or a way to sign in.
 *
 * @param onSignIn opens the sign-in screen (Settings). Without it the Google button signs in right
 *   here (the Share and Join screens, where the reason is already on screen).
 * @param onOpenProfile opens the profile screen from the name row.
 */
@Composable
fun AccountSettingsCard(modifier: Modifier = Modifier, onSignIn: (() -> Unit)? = null, onOpenProfile: (() -> Unit)? = null) {
    val vm = appViewModel { AccountViewModel(this) }
    val account by vm.account.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.message.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    SurfaceCard(modifier.fillMaxWidth()) {
        val a = account
        if (a == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.CloudSync, Travel.colors.accent, size = 44.dp, iconSize = 22.dp)
                Spacer(Modifier.width(Space.md))
                Column(Modifier.weight(1f)) {
                    Text("Sync and share trips", style = Travel.type.titleSmall, color = Travel.colors.ink)
                    Text(
                        "Sign in to keep trips on all your devices and plan them together with fellow travellers.",
                        style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                    )
                }
            }
            Spacer(Modifier.height(Space.lg))
            if (onSignIn != null) {
                PrimaryButton("Sign in", onClick = onSignIn, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountCircle)
            } else {
                GoogleSignInButton(
                    onClick = { context.findActivity()?.let(vm::signIn) },
                    modifier = Modifier.fillMaxWidth(),
                    loading = busy != null,
                )
            }
        } else {
            val p = profile
            Row(
                Modifier.fillMaxWidth().clip(Shapes.md)
                    .then(if (onOpenProfile != null) Modifier.clickable(onClick = onOpenProfile) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PersonAvatar(p?.initials ?: "?", p?.photo ?: a.avatarUrl, a.id, size = 48.dp)
                Spacer(Modifier.width(Space.md))
                Column(Modifier.weight(1f)) {
                    Text(p?.name ?: a.name, style = Travel.type.titleSmall, color = Travel.colors.ink)
                    Text(a.email, style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                    if (onOpenProfile != null && p != null && p.phone.isBlank() && !p.hasCustomPhoto && p.displayName.isBlank()) {
                        Text("Add a photo and phone number", style = Travel.type.bodySmall, color = Travel.colors.accent)
                    }
                }
                if (onOpenProfile != null) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Edit profile", tint = Travel.colors.inkFaint)
                }
            }
            Spacer(Modifier.height(Space.md))
            Hairline()
            SyncStatusRow(status, now, onSync = vm::syncNow)
            Hairline()
            AccountActionRow(Icons.AutoMirrored.Rounded.Logout, "Sign out", "Trips stay on this phone", Travel.colors.inkSoft) { confirmSignOut = true }
            AccountActionRow(Icons.Rounded.PersonRemove, "Delete account", "Removes your synced data from the cloud", Travel.colors.danger) { confirmDelete = true }
        }
    }

    busy?.takeIf { account != null }?.let {
        AlertDialog(
            onDismissRequest = {},
            containerColor = Travel.colors.cardHigh,
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Travel.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(Space.lg))
                    Text(it, style = Travel.type.body, color = Travel.colors.ink)
                }
            },
            confirmButton = {},
        )
    }
    if (confirmSignOut) {
        ConfirmDialog(
            "Sign out?",
            "Your trips stay on this phone but stop syncing. Changes made while signed out sync when you sign in again with the same account.",
            "Sign out", vm::signOut, { confirmSignOut = false }, destructive = false,
        )
    }
    if (confirmDelete) {
        // Null while loading; the list names trips that will go for everyone on them.
        val sharedTrips by produceState<List<String>?>(null) { value = vm.ownedSharedTrips() }
        DeleteAccountDialog(sharedTrips, onConfirm = vm::deleteAccount, onDismiss = { confirmDelete = false })
    }
}

/**
 * Home card for people with trips who haven't signed in: back up and share. [onSignIn] opens the
 * sign-in screen; [onClose] hides the card for good.
 */
@Composable
fun SignInPromptCard(onClose: () -> Unit, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(Icons.Rounded.CloudSync, Travel.colors.accent, size = 44.dp, iconSize = 22.dp)
            Spacer(Modifier.width(Space.md))
            Column(Modifier.weight(1f)) {
                Text("Back up and share your trips", style = Travel.type.titleSmall, color = Travel.colors.ink)
                Text(
                    "Sign in to keep your trips safe in your account, use them on other devices and plan together.",
                    style = Travel.type.bodySmall, color = Travel.colors.inkFaint,
                )
            }
            Icon(
                Icons.Rounded.Close, contentDescription = "Close",
                tint = Travel.colors.inkFaint,
                modifier = Modifier.clip(Shapes.pill).clickable(onClick = onClose).padding(6.dp).size(18.dp),
            )
        }
        Spacer(Modifier.height(Space.lg))
        PrimaryButton("Sign in", onClick = onSignIn, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountCircle)
    }
}

/** How sync is doing, in words, with a button when there's something to send or a failure to retry. */
@Composable
private fun SyncStatusRow(status: SyncStatus, now: Long, onSync: () -> Unit) {
    val summary = syncSummary(status, now)
    val tint = summary.tint()
    val spinning = summary.kind == SyncSummary.Kind.SYNCING || summary.kind == SyncSummary.Kind.DOWNLOADING && !status.waitingForWifi
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).clickable(enabled = summary.canRetry, onClick = onSync).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (spinning) {
            Box(Modifier.size(38.dp).clip(Shapes.md).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = tint, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
        } else {
            IconBadge(summary.icon(), tint, size = 38.dp, iconSize = 19.dp)
        }
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(summary.title, style = Travel.type.titleSmall, color = if (summary.kind == SyncSummary.Kind.ERROR) tint else Travel.colors.ink)
            summary.detail?.let { Text(it, style = Travel.type.bodySmall, color = Travel.colors.inkFaint) }
        }
        if (summary.canRetry) {
            Spacer(Modifier.width(Space.sm))
            Row(
                Modifier.clip(Shapes.pill).background(tint.copy(alpha = 0.14f)).clickable(onClick = onSync).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (summary.kind == SyncSummary.Kind.ERROR) "Retry" else "Sync now", style = Travel.type.label, color = tint)
            }
        }
    }
}

@Composable
private fun AccountActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, tint, size = 38.dp, iconSize = 19.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = Travel.type.titleSmall, color = if (tint == Travel.colors.danger) tint else Travel.colors.ink)
            Text(subtitle, style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
    }
}

/**
 * Deleting an account cannot be undone, so it asks for DELETE to be typed, like clearing app data.
 * Shared trips the user owns are named, since they go for everyone on them.
 */
@Composable
private fun DeleteAccountDialog(sharedTrips: List<String>?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Travel.colors.cardHigh,
        shape = Shapes.lg,
        icon = { IconBadge(Icons.Rounded.PersonRemove, Travel.colors.danger, size = 52.dp, iconSize = 26.dp) },
        title = { Text("Delete your account?", style = Travel.type.title, color = Travel.colors.ink) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Your account, the trips you own and their photos will be permanently deleted from the cloud, " +
                        "and you will leave trips others shared with you. This cannot be undone.",
                    style = Travel.type.body, color = Travel.colors.inkSoft,
                )
                if (sharedTrips == null) {
                    Spacer(Modifier.height(Space.md))
                    Text("Checking your shared trips…", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                } else if (sharedTrips.isNotEmpty()) {
                    Spacer(Modifier.height(Space.md))
                    Text(
                        if (sharedTrips.size == 1) "This trip is shared with other people. It will be deleted for everyone on it:"
                        else "These trips are shared with other people. They will be deleted for everyone on them:",
                        style = Travel.type.body, color = Travel.colors.danger,
                    )
                    Spacer(Modifier.height(Space.xs))
                    sharedTrips.forEach { name ->
                        Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Group, contentDescription = null, tint = Travel.colors.inkFaint, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Space.sm))
                            Text(name, style = Travel.type.titleSmall, color = Travel.colors.ink)
                        }
                    }
                }
                Spacer(Modifier.height(Space.md))
                Text("All your trips stay on this phone.", style = Travel.type.body, color = Travel.colors.inkSoft)
                Spacer(Modifier.height(Space.lg))
                FormField("Type DELETE to confirm", text, { text = it }, placeholder = "DELETE", capitalization = KeyboardCapitalization.Characters)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }, enabled = text.trim() == "DELETE") {
                Text("Delete account", style = Travel.type.label, color = if (text.trim() == "DELETE") Travel.colors.danger else Travel.colors.inkFaint)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", style = Travel.type.label, color = Travel.colors.inkSoft) } },
    )
}

internal fun android.content.Context.findActivity(): Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
