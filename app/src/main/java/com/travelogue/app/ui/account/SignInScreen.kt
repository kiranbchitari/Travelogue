package com.travelogue.app.ui.account

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.R
import com.travelogue.app.core.designsystem.components.*
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.sync.SignInCancelled
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.common.appViewModel
import com.travelogue.app.ui.navigation.Nav
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The "Sign in with Google" button, drawn the way Google's branding guidelines ask: the coloured G on
 * white (or near-black in dark themes) with a thin outline and the words in Roboto Medium.
 */
@Composable
fun GoogleSignInButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    text: String = "Sign in with Google",
) {
    val dark = Travel.colors.isDark
    val fill = if (dark) Color(0xFF131314) else Color.White
    val outline = if (dark) Color(0xFF8E918F) else Color(0xFF747775)
    val label = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    Row(
        modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(50))
            .background(fill)
            .border(BorderStroke(1.dp, outline), RoundedCornerShape(50))
            .clickable(enabled = !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = label, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        } else {
            Image(painterResource(R.drawable.ic_google_g), contentDescription = null, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            if (loading) "Signing in…" else text,
            color = label,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            maxLines = 1,
        )
    }
}

class SignInViewModel(private val c: AppContainer) : ViewModel() {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _done = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    /** Fires after signing in: true when the profile step was already shown on this phone. */
    val done: SharedFlow<Boolean> = _done

    val signedIn get() = c.accounts.currentUserId != null

    fun signIn(activity: Activity) = viewModelScope.launch {
        _busy.value = true
        _error.value = null
        runCatching { c.accounts.signInWithGoogle(activity) }
            .onSuccess {
                val shown = c.settings.current().profileSetupShown
                c.settings.setProfileSetupShown(true)
                _done.tryEmit(shown)
            }
            .onFailure { if (it !is SignInCancelled) _error.value = it.message ?: "Couldn't sign in. Try again." }
        _busy.value = false
    }
}

/**
 * Why to sign in and the Google button. Opened from Settings and the Home card. After the first
 * sign-in on this phone it moves on to the profile step; otherwise it closes.
 */
@Composable
fun SignInScreen(nav: Nav) {
    val vm = appViewModel { SignInViewModel(this) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) {
        if (vm.signedIn) nav.back()
        vm.done.collect { profileShown -> if (profileShown) nav.back() else nav.replaceSignInWithProfileSetup() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Travel.colors.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = Space.gutter)
            .padding(bottom = Space.xl),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = Space.sm)) {
            CircleIconButton(Icons.Rounded.Close, nav::back, contentDescription = "Close")
        }
        Box(Modifier.fillMaxWidth().height(230.dp).clip(Shapes.lg)) {
            GradientArt("travelogue-sign-in", Modifier.matchParentSize())
            BottomScrim(0.75f, 0.85f)
            Column(Modifier.align(Alignment.BottomStart).padding(Space.xl)) {
                Overline("Travelogue account", color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.height(4.dp))
                Text("Your trips,\neverywhere you go.", style = Travel.type.headline, color = Color.White)
            }
        }
        Spacer(Modifier.height(Space.xl))
        Text(
            "Sign in to keep your journal safe and plan trips with the people you travel with.",
            style = Travel.type.body, color = Travel.colors.inkSoft,
        )
        Spacer(Modifier.height(Space.lg))
        Benefit(Icons.Rounded.CloudDone, Travel.colors.sage, "Backed up", "Trips, photos and receipts are saved to your account.")
        Benefit(Icons.Rounded.Devices, Travel.colors.secondary, "On every phone", "Sign in on a new phone and everything comes back.")
        Benefit(Icons.Rounded.Groups, Travel.colors.gold, "Plan together", "Invite fellow travellers to add places, expenses and photos.")
        Spacer(Modifier.height(Space.xl))
        error?.let {
            Text(it, style = Travel.type.bodySmall, color = Travel.colors.danger, modifier = Modifier.padding(bottom = Space.md))
        }
        GoogleSignInButton(
            onClick = { context.findActivity()?.let(vm::signIn) },
            modifier = Modifier.fillMaxWidth(),
            loading = busy,
        )
        Spacer(Modifier.height(Space.sm))
        Text(
            "Not now",
            style = Travel.type.label,
            color = Travel.colors.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(Shapes.pill).clickable(onClick = nav::back).padding(vertical = 14.dp),
        )
        Spacer(Modifier.height(Space.md))
        val note = buildAnnotatedString {
            append("Travelogue works fully without an account. When you sign in, Google shares your name, email address and profile photo with Travelogue. ")
            withStyle(SpanStyle(color = Travel.colors.inkSoft, textDecoration = TextDecoration.Underline)) { append("Privacy policy") }
        }
        Text(
            note,
            style = Travel.type.bodySmall,
            color = Travel.colors.inkFaint,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(Shapes.sm).clickable {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
            }.padding(Space.xs),
        )
    }
}

@Composable
private fun Benefit(icon: ImageVector, tint: Color, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, tint, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(title, style = Travel.type.titleSmall, color = Travel.colors.ink)
            Text(text, style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
        }
    }
}

const val PRIVACY_URL = "https://kiranbchitari.github.io/Travelogue/privacy.html"
