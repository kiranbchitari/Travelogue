package com.travelogue.app.ui.status

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.util.Fmt
import com.travelogue.app.data.sync.SyncStatus
import com.travelogue.app.ui.common.appContainer
import kotlinx.coroutines.delay

/** How sync is doing, in a few words: what the status line and the Settings card say. */
data class SyncSummary(
    val kind: Kind,
    /** "Synced 2 minutes ago", "3 changes waiting", "No connection". */
    val title: String,
    /** A longer line for Settings, or null. */
    val detail: String?,
) {
    enum class Kind { SYNCING, OK, WAITING, OFFLINE, ERROR, DOWNLOADING }

    val canRetry get() = kind == Kind.ERROR || kind == Kind.WAITING
}

fun syncSummary(s: SyncStatus, now: Long): SyncSummary {
    val last = s.lastSyncedAt?.let { "Last synced ${Fmt.ago(it, now)}" }
    val waiting = if (s.pending == 1) "1 change waiting" else "${s.pending} changes waiting"
    return when {
        s.offline -> SyncSummary(
            SyncSummary.Kind.OFFLINE,
            if (s.pending > 0) "Offline · $waiting" else "Offline",
            "Changes are saved on this phone and sync when you're back online." + (last?.let { " $it." } ?: ""),
        )
        s.syncing -> SyncSummary(SyncSummary.Kind.SYNCING, "Syncing…", last)
        s.error != null -> SyncSummary(SyncSummary.Kind.ERROR, "Sync didn't finish", s.error + (last?.let { " $it." } ?: ""))
        s.downloadsRemaining > 0 && s.waitingForWifi -> SyncSummary(
            SyncSummary.Kind.DOWNLOADING,
            "${photos(s.downloadsRemaining)} waiting for Wi-Fi",
            "Photos from shared trips download on Wi-Fi. You can change this in Settings.",
        )
        s.downloadsRemaining > 0 -> SyncSummary(SyncSummary.Kind.DOWNLOADING, "Downloading ${photos(s.downloadsRemaining)}…", last)
        s.pending > 0 -> SyncSummary(SyncSummary.Kind.WAITING, waiting, last ?: "Tap to sync now")
        s.lastSyncedAt != null -> SyncSummary(SyncSummary.Kind.OK, "Synced ${Fmt.ago(s.lastSyncedAt, now)}", "Everything is up to date")
        else -> SyncSummary(SyncSummary.Kind.WAITING, "Not synced yet", "Tap to sync now")
    }
}

private fun photos(n: Int) = if (n == 1) "1 photo" else "$n photos"

fun SyncSummary.icon(): ImageVector = when (kind) {
    SyncSummary.Kind.SYNCING -> Icons.Rounded.Sync
    SyncSummary.Kind.OK -> Icons.Rounded.CloudDone
    SyncSummary.Kind.WAITING -> Icons.Rounded.CloudUpload
    SyncSummary.Kind.OFFLINE -> Icons.Rounded.CloudOff
    SyncSummary.Kind.ERROR -> Icons.Rounded.ErrorOutline
    SyncSummary.Kind.DOWNLOADING -> Icons.Rounded.CloudDownload
}

@Composable
fun SyncSummary.tint(): Color = when (kind) {
    SyncSummary.Kind.ERROR -> Travel.colors.danger
    SyncSummary.Kind.OFFLINE -> Travel.colors.gold
    else -> Travel.colors.accent
}

/** The current time, ticking every 30 seconds so "synced 2 minutes ago" stays true. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * A small one-line pill: "Synced just now", "Offline · 2 changes waiting", "Downloading 12 photos…",
 * or "Sync didn't finish · Retry". Shows nothing while signed out. Tapping it syncs now.
 *
 * @param quietWhenOk show the pill only when something needs attention: offline, a failed sync, or
 *   photos downloading (for busy screens). Routine syncs and a few seconds of waiting changes stay quiet.
 */
@Composable
fun SyncStatusLine(modifier: Modifier = Modifier, quietWhenOk: Boolean = false) {
    val c = appContainer()
    val account by c.accounts.account.collectAsStateWithLifecycle()
    val status by c.sync.status.collectAsStateWithLifecycle()
    if (account == null) return
    val now = rememberNow()
    val summary = syncSummary(status, now)
    if (quietWhenOk && summary.kind in QuietKinds) return
    val tint = summary.tint()
    Row(
        modifier
            .clip(RoundedPill)
            .background(Travel.colors.card)
            .clickable(enabled = summary.kind != SyncSummary.Kind.SYNCING) { c.sync.requestSync() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (summary.kind == SyncSummary.Kind.SYNCING || summary.kind == SyncSummary.Kind.DOWNLOADING && !status.waitingForWifi) {
            CircularProgressIndicator(color = tint, strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp))
        } else {
            Icon(summary.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(summary.title, style = Travel.type.bodySmall, color = Travel.colors.inkSoft)
        if (summary.kind == SyncSummary.Kind.ERROR) {
            Text(" · Retry", style = Travel.type.bodySmall, color = tint)
        }
    }
}

private val QuietKinds = setOf(SyncSummary.Kind.OK, SyncSummary.Kind.SYNCING, SyncSummary.Kind.WAITING)

private val RoundedPill = androidx.compose.foundation.shape.RoundedCornerShape(50)
