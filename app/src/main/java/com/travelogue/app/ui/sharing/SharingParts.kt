package com.travelogue.app.ui.sharing

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.travelogue.app.core.designsystem.components.ChoicePill
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.data.sync.TripMember
import com.travelogue.app.ui.common.appContainer
import kotlinx.coroutines.flow.map

/** "Owner", "Can edit" or "Can view". */
fun roleLabel(role: String): String = when (role) {
    TripMember.ROLE_OWNER -> "Owner"
    TripMember.ROLE_VIEWER -> "Can view"
    else -> "Can edit"
}

/** What a role lets the person joining do, in one sentence. */
fun roleMeaning(role: String): String = when (role) {
    TripMember.ROLE_VIEWER -> "You'll see the plan, expenses, photos and diary as they change, but you won't be able to edit them."
    else -> "You'll be able to add places, expenses, photos and diary entries, and see everyone's changes within seconds."
}

/** Two pills to pick between editing and view-only access. */
@Composable
fun RoleChoice(role: String, onRole: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        ChoicePill("Can edit", role != TripMember.ROLE_VIEWER, { onRole(TripMember.ROLE_EDITOR) }, icon = Icons.Rounded.Edit)
        ChoicePill("Can view", role == TripMember.ROLE_VIEWER, { onRole(TripMember.ROLE_VIEWER) }, icon = Icons.Rounded.Visibility)
    }
}

/**
 * Returns a function that asks for the notification permission (Android 13+), at most once per
 * screen visit, and only while trip notifications are on in Settings.
 */
@Composable
fun rememberNotificationAsk(): () -> Unit {
    val context = LocalContext.current
    val c = appContainer()
    val notifyFlow = remember(c) { c.settings.settings.map { it.notifyTripChanges } }
    val notify by notifyFlow.collectAsStateWithLifecycle(initialValue = false)
    val notifyNow by rememberUpdatedState(notify)
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(context, launcher) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !asked && notifyNow &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                asked = true
                runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
    }
}

/** A QR code for [text], dark on white so any camera can read it. */
fun qrCode(text: String, size: Int = 512): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h) { i -> if (matrix.get(i % w, i / w)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Opens the share sheet with a friendly message and the invite link. */
fun shareInviteLink(context: Context, tripName: String, role: String, url: String) {
    val what = if (role == TripMember.ROLE_VIEWER) "follow along with" else "plan"
    val text = "Come $what \"$tripName\" with me on Travelogue! Open this link on your Android phone to join:\n$url"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Share invite link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun copyToClipboard(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
}
