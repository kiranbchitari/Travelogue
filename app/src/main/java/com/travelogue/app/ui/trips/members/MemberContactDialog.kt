package com.travelogue.app.ui.trips.members

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.travelogue.app.core.designsystem.theme.Shapes
import com.travelogue.app.core.designsystem.theme.Space
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.sync.TripMember

/** A fellow traveller's details: photo, name, role, and ways to reach them (phone if they added one, email). */
@Composable
fun MemberContactDialog(member: TripMember, onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }
    }
    val phone = member.phone?.trim()?.takeIf { it.isNotBlank() }
    val email = member.email?.takeIf { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Travel.colors.cardHigh,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Travel.colors.accent) } },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MemberAvatar(member, size = 72.dp)
                Spacer(Modifier.height(Space.md))
                Text(member.displayName.ifBlank { "Someone" }, style = Travel.type.title, color = Travel.colors.ink, textAlign = TextAlign.Center)
                Text(member.roleLabel(), style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                Spacer(Modifier.height(Space.lg))
                if (phone != null) {
                    Text(phone, style = Travel.type.body, color = Travel.colors.ink)
                    Spacer(Modifier.height(Space.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Action(Icons.Rounded.Call, "Call") { open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)))) }
                        Action(Icons.AutoMirrored.Rounded.Chat, "Message") { open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)))) }
                        if (email != null) Action(Icons.Rounded.Email, "Email") { open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))) }
                    }
                } else {
                    if (email != null) {
                        Text(email, style = Travel.type.body, color = Travel.colors.ink)
                        Spacer(Modifier.height(Space.sm))
                        Action(Icons.Rounded.Email, "Email") { open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))) }
                        Spacer(Modifier.height(Space.md))
                    }
                    Text("No phone number added yet.", style = Travel.type.bodySmall, color = Travel.colors.inkFaint)
                }
            }
        },
    )
}

@Composable
private fun Action(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(Shapes.md).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(44.dp).clip(Shapes.pill).background(Travel.colors.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Travel.colors.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = Travel.type.bodySmall, color = Travel.colors.inkSoft)
    }
}
