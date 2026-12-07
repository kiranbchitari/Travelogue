package com.travelogue.app.ui.account

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.sync.Profile
import com.travelogue.app.data.sync.ProfileRepository
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.Nav
import com.travelogue.app.ui.trips.members.PersonAvatar
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ProfileViewModel(private val c: AppContainer) : ViewModel() {
    val profile: StateFlow<Profile?> = c.profiles.profile

    var loaded by mutableStateOf(false); private set
    var name by mutableStateOf("")
    var phone by mutableStateOf("")
    var nameError by mutableStateOf<String?>(null); private set
    var phoneError by mutableStateOf<String?>(null); private set
    var saving by mutableStateOf(false); private set
    var photoBusy by mutableStateOf(false); private set
    var finished by mutableStateOf(false); private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val messages: SharedFlow<String> = _messages

    init {
        viewModelScope.launch {
            runCatching { c.profiles.refresh() }
            profile.value?.let { p ->
                name = p.displayName.ifBlank { p.googleName }
                phone = p.phone
            }
            loaded = true
        }
    }

    fun save() {
        val p = profile.value ?: return
        val n = name.trim()
        nameError = if (n.length > 60) "Keep it under 60 characters" else null
        phoneError = ProfileRepository.phoneError(phone)
        if (nameError != null || phoneError != null) return
        viewModelScope.launch {
            saving = true
            // The Google name needs no copy: leaving it blank keeps it in step with the Google account.
            runCatching { c.profiles.save(if (n == p.googleName) "" else n, phone) }
                .onSuccess {
                    // Trip mates see the new name and number after their next sync; refresh our own list too.
                    c.sync.requestSync()
                    finished = true
                }
                .onFailure { _messages.tryEmit("Couldn't save your profile. Check your connection and try again.") }
            saving = false
        }
    }

    fun setPhoto(uri: Uri) = viewModelScope.launch {
        photoBusy = true
        runCatching { c.profiles.setPhoto(uri) }
            .onSuccess { _messages.tryEmit("Profile photo updated"); c.sync.requestSync() }
            .onFailure { _messages.tryEmit(it.message?.takeIf { m -> m.length < 80 } ?: "Couldn't upload the photo. Try again.") }
        photoBusy = false
    }

    fun removePhoto() = viewModelScope.launch {
        photoBusy = true
        runCatching { c.profiles.removePhoto() }
            .onSuccess { c.sync.requestSync() }
            .onFailure { _messages.tryEmit("Couldn't remove the photo. Check your connection.") }
        photoBusy = false
    }
}

/**
 * The signed-in user's profile: photo, the name fellow travellers see, and an optional phone number.
 * [setup] is the step right after the first sign-in, with "Skip for now".
 */
@Composable
fun ProfileScreen(nav: Nav, setup: Boolean) {
    val vm = appViewModel(key = "profile") { ProfileViewModel(this) }
    val profile by vm.profile.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::setPhoto) }
    val choosePhoto = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LaunchedEffect(vm) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }
    LaunchedEffect(vm.finished) { if (vm.finished) nav.back() }
    // Signed out from another screen while this one was open.
    LaunchedEffect(profile == null && vm.loaded) { if (profile == null && vm.loaded) nav.back() }

    ScreenScaffold(
        title = if (setup) "Your profile" else "Profile",
        subtitle = "How fellow travellers see you",
        onBack = nav::back,
        actions = {
            CircleIconButton(Icons.Rounded.Check, vm::save, contentDescription = "Save", tint = Travel.colors.onAccent, background = Travel.colors.accent)
        },
    ) { padding ->
        val p = profile
        if (!vm.loaded || p == null) {
            LoadingState(Modifier.padding(padding))
            return@ScreenScaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.gutter)
                .padding(top = Space.sm, bottom = Space.huge),
            verticalArrangement = Arrangement.spacedBy(Space.xxl),
        ) {
            PhotoPicker(p, vm.name, vm.photoBusy, onChoose = choosePhoto, onRemove = vm::removePhoto)

            FormSection("About you") {
                FormField(
                    "Name", vm.name, { vm.name = it },
                    placeholder = p.googleName.ifBlank { "Your name" }, error = vm.nameError,
                    capitalization = KeyboardCapitalization.Words,
                )
                Hint("Shown to people on your shared trips, on invites and next to what you add.")
            }

            FormSection("Contact") {
                FormField(
                    "Phone number", vm.phone, { vm.phone = it },
                    placeholder = "+91 98765 43210", error = vm.phoneError,
                    keyboardType = KeyboardType.Phone, leadingIcon = Icons.Rounded.Phone,
                )
                Hint("Optional. People on your shared trips can see it, so they can call or message you on the road.")
                EmailRow(p.email)
            }

            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                PrimaryButton(
                    if (setup) "Save and continue" else "Save changes",
                    vm::save,
                    Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Check,
                    loading = vm.saving,
                )
                if (setup) {
                    Text(
                        "Skip for now",
                        style = Travel.type.label,
                        color = Travel.colors.inkSoft,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clip(Shapes.pill).clickable(onClick = nav::back).padding(vertical = 14.dp),
                    )
                }
            }
        }
    }
}

/** The big round photo with a camera badge, and buttons to change it or go back to the Google photo. */
@Composable
private fun PhotoPicker(p: Profile, typedName: String, busy: Boolean, onChoose: () -> Unit, onRemove: () -> Unit) {
    val initials = (typedName.ifBlank { p.name }).split(' ', '.', '_').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifBlank { "?" }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(120.dp).clip(CircleShape).clickable(enabled = !busy, onClick = onChoose)) {
            PersonAvatar(initials, p.photo, p.id, Modifier.matchParentSize(), size = 120.dp)
            if (busy) {
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                }
            }
        }
        // The camera badge sits on the circle's edge, outside its clip.
        Box(Modifier.offset(x = 42.dp, y = (-34).dp).size(36.dp).clip(CircleShape).background(Travel.colors.accent)
            .border(2.dp, Travel.colors.background, CircleShape).clickable(enabled = !busy, onClick = onChoose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.CameraAlt, contentDescription = "Change photo", tint = Travel.colors.onAccent, modifier = Modifier.size(18.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), modifier = Modifier.offset(y = (-20).dp)) {
            SmallAction(if (p.photo == null) "Add photo" else "Change photo", enabled = !busy, onClick = onChoose)
            if (p.hasCustomPhoto) {
                SmallAction(if (p.googlePhoto.isNotBlank()) "Use Google photo" else "Remove photo", enabled = !busy, onClick = onRemove)
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text,
        style = Travel.type.label,
        color = if (enabled) Travel.colors.accent else Travel.colors.inkFaint,
        modifier = Modifier.clip(Shapes.pill).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = Travel.type.bodySmall, color = Travel.colors.inkFaint, modifier = Modifier.padding(horizontal = 4.dp))
}

/** The email can't be changed here: it's the Google account's. */
@Composable
private fun EmailRow(email: String) {
    Row(
        Modifier.fillMaxWidth().clip(Shapes.md).background(Travel.colors.card).padding(horizontal = Space.lg, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Email, contentDescription = null, tint = Travel.colors.inkFaint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(email, style = Travel.type.body, color = Travel.colors.ink)
            Text("From your Google account", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
    }
}
