package com.travelogue.app.ui.account

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.travelogue.app.R
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.sync.SignInCancelled
import com.travelogue.app.di.AppContainer
import com.travelogue.app.ui.common.appViewModel
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The "Sign in with Google" button, drawn the way Google's branding guidelines ask: the coloured G on
 * white (or near-black in dark themes) with a thin outline and the words in Roboto Medium. [dark]
 * picks the near-black version; pass false to keep it white on top of dark artwork.
 */
@Composable
fun GoogleSignInButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    text: String = "Sign in with Google",
    dark: Boolean = Travel.colors.isDark,
    minHeight: Dp = 52.dp,
) {
    val fill = if (dark) Color(0xFF131314) else Color.White
    val outline = if (dark) Color(0xFF8E918F) else Color(0xFF747775)
    val label = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    Row(
        modifier
            .heightIn(min = minHeight)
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

    fun signIn(activity: Activity) = viewModelScope.launch {
        _busy.value = true
        _error.value = null
        // Once signed in, the app opens by itself (AppRoot shows it as soon as there is an account).
        runCatching { c.accounts.signInWithGoogle(activity) }
            .onFailure { if (it !is SignInCancelled) _error.value = it.message ?: "Couldn't sign in. Try again." }
        _busy.value = false
    }
}

/**
 * The way into the app: shown whenever nobody is signed in (first launch, after signing out or
 * deleting the account). Trips already on the phone are kept and join the account on first sign-in.
 *
 * The page is the Travelogue mark come to life: a sun setting over water at dusk, the name above it
 * and the sign-in button below. It looks the same in every theme and in light or dark, the way a
 * front door does.
 */
@Composable
fun SignInScreen() {
    val vm = appViewModel { SignInViewModel(this) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LightSystemBarIcons()

    // The words settle into place once, when the page first shows; the water never stops moving.
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(900, delayMillis = 120, easing = FastOutSlowInEasing)) }
    val drift by rememberInfiniteTransition(label = "water")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "drift")

    BoxWithConstraints(Modifier.fillMaxSize().background(Dusk.Deep)) {
        val pageHeight = maxHeight
        // Short phones drop the second line of words so the sun keeps its size.
        val compact = pageHeight < 700.dp
        val narrow = maxWidth < 400.dp
        // Where the open stretch between the name and the sign-in words is; the sun sets inside it.
        var gap by remember { mutableStateOf<ClosedFloatingPointRange<Float>?>(null) }
        Canvas(Modifier.fillMaxSize()) { drawDusk(drift, gap) }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = pageHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The name, up in the sky.
            Column(
                Modifier
                    .statusBarsPadding()
                    .padding(top = pageHeight * 0.075f)
                    .padding(horizontal = PageGutter)
                    .graphicsLayer {
                        alpha = enter.value
                        translationY = (enter.value - 1f) * 14.dp.toPx()
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Travelogue",
                    style = Travel.type.display.copy(fontSize = 46.sp, lineHeight = 50.sp),
                    color = Color.White,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Every journey, kept beautifully.",
                    style = Travel.type.bodyLarge,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                )
            }

            // The sun sets in the gap.
            Spacer(
                Modifier.weight(1f).heightIn(min = 150.dp).onGloballyPositioned {
                    val top = it.positionInRoot().y
                    gap = top..(top + it.size.height)
                },
            )

            // Signing in, down on the dark water. The fade keeps the words clear of the reflection on short screens.
            Column(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.22f to Dusk.Deep.copy(alpha = 0.86f), 1f to Dusk.Deep.copy(alpha = 0.96f)))
                    }
                    .navigationBarsPadding()
                    .padding(horizontal = PageGutter)
                    .padding(top = BlockFade, bottom = 16.dp)
                    .graphicsLayer {
                        alpha = enter.value
                        translationY = (1f - enter.value) * 24.dp.toPx()
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 440.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Sign in to start your journey",
                        style = Travel.type.headline.copy(fontSize = if (narrow) 22.sp else 25.sp),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (!compact) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Plans, money and memories stay with your account.",
                            style = Travel.type.body,
                            color = Color.White.copy(alpha = 0.68f),
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(if (compact) 16.dp else 22.dp))
                    Perks()
                    Spacer(Modifier.height(if (compact) 16.dp else 22.dp))
                    error?.let {
                        Text(
                            it,
                            style = Travel.type.bodySmall,
                            color = Dusk.Error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                    GoogleSignInButton(
                        onClick = { context.findActivity()?.let(vm::signIn) },
                        modifier = Modifier.fillMaxWidth(),
                        loading = busy,
                        text = "Continue with Google",
                        dark = false,
                        minHeight = 56.dp,
                    )
                    Spacer(Modifier.height(12.dp))
                    val note = buildAnnotatedString {
                        append("Google shares your name, email address and profile photo with Travelogue. ")
                        withStyle(SpanStyle(color = Color.White.copy(alpha = 0.85f), textDecoration = TextDecoration.Underline)) { append("Privacy policy") }
                    }
                    Text(
                        note,
                        style = Travel.type.bodySmall,
                        color = Color.White.copy(alpha = 0.55f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
                        }.padding(4.dp),
                    )
                }
            }
        }
    }
}

private val PageGutter = 24.dp

/** Empty space at the top of the sign-in block, where the water fades to dark before the words start. */
private val BlockFade = 36.dp

/** What signing in gets you, in one quiet row of frosted glass. */
@Composable
private fun Perks() {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.13f), shape)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Perk(Icons.Rounded.CloudDone, "Backed up", Modifier.weight(1f))
        PerkDivider()
        Perk(Icons.Rounded.Devices, "Sync anywhere", Modifier.weight(1f))
        PerkDivider()
        Perk(Icons.Rounded.Groups, "Plan together", Modifier.weight(1f))
    }
}

@Composable
private fun Perk(icon: ImageVector, label: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = Dusk.SunLow, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = Travel.type.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun PerkDivider() {
    Box(Modifier.width(1.dp).height(30.dp).background(Color.White.copy(alpha = 0.14f)))
}

/** White status and navigation bar icons while this dark page is up; the app's own choice comes back after. */
@Composable
private fun LightSystemBarIcons() {
    val view = LocalView.current
    val dark = Travel.colors.isDark
    if (view.isInEditMode) return
    DisposableEffect(dark) {
        val controller = view.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = !dark
            controller?.isAppearanceLightNavigationBars = !dark
        }
    }
}

// The dusk scene ---------------------------------------------------------------------------------

/** The sign-in page's dusk scene on its own, for the first thing a new traveller sees on Home. */
@Composable
internal fun DuskArt(modifier: Modifier = Modifier) {
    val drift by rememberInfiniteTransition(label = "water")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "drift")
    Canvas(modifier.background(Dusk.Deep)) {
        // The sun sits in the upper half; the lower part is dark water for words to sit on.
        drawDusk(drift, (size.height * 0.1f)..(size.height * 0.56f))
    }
}

private object Dusk {
    /** The bottom of the water, and the colour behind everything. */
    val Deep = Color(0xFF06060E)
    val SkyTop = Color(0xFF080A1E)
    val SkyHigh = Color(0xFF1C1640)
    val SkyMid = Color(0xFF5A2A60)
    val SkyLow = Color(0xFFC24F52)
    val SkyGlow = Color(0xFFF4873F)
    val SkyHorizon = Color(0xFFFFBE66)
    val SunHigh = Color(0xFFFFF6D8)
    val SunLow = Color(0xFFFFCB70)
    val Glint = Color(0xFFFFE2A4)
    val HillFar = Color(0xFF6E2F5C)
    val HillNear = Color(0xFF2A1238)
    val Error = Color(0xFFFFB4A8)
}

private class Star(val x: Float, val y: Float, val size: Float, val phase: Float)

/** The same sky every time: where each star is (as fractions of the sky), how big, and when it twinkles. */
private val Stars = Random(11).let { r -> List(54) { Star(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat() * 0.9f, r.nextFloat()) } }

/** The reflection past the mark's three lines: how far down (in mark units), half-width, sideways nudge. */
private val Glints = listOf(Triple(26.5f, 4.2f, -3f), Triple(31.5f, 3f, 3.5f), Triple(36f, 2f, -1f))

/**
 * The Travelogue mark as a place: the half sun on the horizon and its three lines on the water, with
 * a dusk sky, far headlands and stars around them. [drift] runs 0 to 1 over and over and moves the
 * water and the stars; every motion uses whole turns of it, so the loop has no seam.
 *
 * [gap] is the open stretch of the page (top to bottom, in pixels) between the name and the sign-in
 * words. The sun sits low in it, so the last glints die out as the words begin, and shrinks when the
 * stretch is short rather than run under the text.
 */
private fun DrawScope.drawDusk(drift: Float, gap: ClosedFloatingPointRange<Float>?) {
    val w = size.width
    val h = size.height
    val top = gap?.start ?: (h * 0.26f)
    // The reflection may run a little way into the fade above the words.
    val bottom = (gap?.endInclusive ?: (h * 0.64f)) + BlockFade.toPx() * 0.55f
    val r = min(min(w * 0.21f, h * 0.115f), (bottom - top) / 3f)
    val horizon = max(top + r * 1.3f, bottom - r * 2.1f)
    val sun = Offset(w / 2f, horizon)
    val turn = 2f * PI.toFloat()

    // Sky, night at the top and fire at the horizon.
    drawRect(
        Brush.verticalGradient(
            0f to Dusk.SkyTop, 0.34f to Dusk.SkyHigh, 0.66f to Dusk.SkyMid,
            0.86f to Dusk.SkyLow, 0.95f to Dusk.SkyGlow, 1f to Dusk.SkyHorizon,
            startY = 0f, endY = horizon,
        ),
        size = Size(w, horizon),
    )
    Stars.forEach { s ->
        val twinkle = 0.7f + 0.3f * sin(turn * (drift * 2f + s.phase))
        drawCircle(Color.White.copy(alpha = (0.8f - s.y * 0.7f) * twinkle), s.size.dp.toPx(), Offset(s.x * w, s.y * horizon * 0.56f))
    }

    // The sun, half under.
    clipRect(0f, 0f, w, horizon) {
        drawCircle(
            Brush.radialGradient(
                0f to Dusk.SunLow.copy(alpha = 0.6f), 0.4f to Dusk.SkyGlow.copy(alpha = 0.28f), 1f to Color.Transparent,
                center = sun, radius = r * 3.4f,
            ),
            radius = r * 3.4f, center = sun,
        )
        drawCircle(Brush.verticalGradient(listOf(Dusk.SunHigh, Dusk.SunLow), startY = horizon - r, endY = horizon), r, sun)
    }

    // Headlands either side, hazy then dark.
    fun headland(fromX: Float, toX: Float, height: Float, color: Color) {
        val d = toX - fromX
        val path = Path().apply {
            moveTo(fromX, horizon - height * 0.62f)
            cubicTo(fromX + d * 0.3f, horizon - height * 1.25f, fromX + d * 0.62f, horizon - height * 0.12f, toX, horizon)
            lineTo(fromX, horizon)
            close()
        }
        drawPath(path, color)
    }
    headland(0f, w * 0.31f, r * 0.5f, Dusk.HillFar)
    headland(w, w * 0.68f, r * 0.62f, Dusk.HillFar)
    headland(0f, w * 0.16f, r * 0.34f, Dusk.HillNear)
    headland(w, w * 0.85f, r * 0.3f, Dusk.HillNear)

    // Two birds heading home.
    fun bird(x: Float, y: Float, s: Float) {
        val wings = Path().apply {
            moveTo(x - s, y - s * 0.35f)
            quadraticTo(x - s * 0.5f, y - s * 0.75f, x, y)
            quadraticTo(x + s * 0.5f, y - s * 0.75f, x + s, y - s * 0.35f)
        }
        drawPath(wings, Dusk.HillNear.copy(alpha = 0.85f), style = Stroke(s * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    bird(sun.x + r * 1.4f, horizon - r * 0.8f, r * 0.085f)
    bird(sun.x + r * 1.72f, horizon - r * 0.66f, r * 0.06f)

    // Water: the sky's last colour for a moment, then dark all the way down.
    drawRect(
        Brush.verticalGradient(
            0f to Color(0xFFC9583F), 0.03f to Color(0xFF7C3152), 0.15f to Color(0xFF2D1741),
            0.4f to Color(0xFF100D24), 1f to Dusk.Deep,
            startY = horizon, endY = h,
        ),
        topLeft = Offset(0f, horizon), size = Size(w, h - horizon),
    )
    clipRect(0f, horizon, w, h) {
        scale(1f, 1.5f, pivot = sun) {
            drawCircle(
                Brush.radialGradient(0f to Dusk.SkyGlow.copy(alpha = 0.3f), 1f to Color.Transparent, center = sun, radius = r * 1.3f),
                radius = r * 1.3f, center = sun,
            )
        }
    }

    // The mark's three lines, breathing, and the glints that trail off below them.
    val k = r / 18f
    listOf(Triple(6f, 24f, 0f), Triple(13f, 16f, 0.3f), Triple(20f, 7f, 0.55f)).forEachIndexed { i, (down, half, ember) ->
        val breathe = 1f + 0.05f * sin(turn * (drift + i * 0.33f))
        val y = horizon + down * k
        drawLine(lerp(Dusk.Glint, Dusk.SkyGlow, ember), Offset(sun.x - half * k * breathe, y), Offset(sun.x + half * k * breathe, y), strokeWidth = 3f * k, cap = StrokeCap.Round)
    }
    Glints.forEachIndexed { i, (down, half, nudge) ->
        val sway = sin(turn * (drift + i * 0.21f))
        val x = sun.x + (nudge + sway * 1.6f) * k
        val y = horizon + down * k
        val alpha = (0.42f - i * 0.11f) * (0.75f + 0.25f * sway)
        drawLine(Dusk.Glint.copy(alpha = alpha), Offset(x - half * k, y), Offset(x + half * k, y), strokeWidth = 1.3f * k, cap = StrokeCap.Round)
    }
}

const val PRIVACY_URL = "https://kiranbchitari.github.io/Travelogue/privacy.html"
