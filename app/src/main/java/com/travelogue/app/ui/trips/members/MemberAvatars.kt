package com.travelogue.app.ui.trips.members

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.data.sync.TripMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Overlapping circles for the people on a shared trip, owner first, with "+N" for the rest.
 * Each circle shows the person's Google photo when there is one, otherwise their initials.
 *
 * @param ring colour of the thin ring that separates the circles; match what they sit on.
 */
@Composable
fun MemberAvatars(
    members: List<TripMember>,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    max: Int = 3,
    ring: Color = Travel.colors.card,
) {
    if (members.isEmpty()) return
    val shown = if (members.size > max) members.take(max - 1) else members
    val extra = members.size - shown.size
    val step = size * 0.68f
    val count = shown.size + if (extra > 0) 1 else 0
    val names = members.joinToString { it.firstName.ifBlank { "someone" } }
    Box(modifier.size(width = step * (count - 1) + size, height = size).semantics { contentDescription = "Shared with $names" }) {
        shown.forEachIndexed { i, m ->
            MemberAvatar(m, Modifier.padding(start = step * i), size = size, ring = ring)
        }
        if (extra > 0) {
            Box(
                Modifier.padding(start = step * shown.size).size(size).clip(CircleShape)
                    .background(Travel.colors.backgroundDeep).border(1.5.dp, ring, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("+$extra", style = Travel.type.label.copy(fontSize = (size.value * 0.36f).sp), color = Travel.colors.inkSoft, maxLines = 1)
            }
        }
    }
}

/** One person's circle: their photo when it has loaded, their initials until then (or if it fails). */
@Composable
fun MemberAvatar(member: TripMember, modifier: Modifier = Modifier, size: Dp = 36.dp, ring: Color? = null) {
    PersonAvatar(member.initials, member.avatarUrl, member.userId, modifier, size, ring)
}

/**
 * A person's circle from their initials, photo address and a stable [seed] for the colour (their user
 * id). Used for trip members and for the signed-in user's own profile.
 */
@Composable
fun PersonAvatar(initials: String, photoUrl: String?, seed: String, modifier: Modifier = Modifier, size: Dp = 36.dp, ring: Color? = null) {
    val tint = Travel.colors.chart[abs(seed.hashCode()) % Travel.colors.chart.size]
    val solid = tint.copy(alpha = 0.18f).compositeOver(Travel.colors.card)
    val photo = rememberAvatarFile(photoUrl)
    Box(
        modifier.size(size).clip(CircleShape).background(solid)
            .then(if (ring != null) Modifier.border(1.5.dp, ring, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, style = Travel.type.label.copy(fontSize = (size.value * 0.38f).sp), color = tint, maxLines = 1)
        if (photo != null) {
            AsyncImage(
                model = photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().padding(if (ring != null) 1.5.dp else 0.dp).clip(CircleShape),
            )
        }
    }
}

/** "Owner", "Can edit" or "Can view". */
fun TripMember.roleLabel(): String = when {
    isOwner -> "Owner"
    canEdit -> "Can edit"
    else -> "Can view"
}

/** "You" for the signed-in user, otherwise the person's name. */
fun TripMember.nameFor(meId: String?): String = if (userId == meId) "You" else displayName.ifBlank { "Someone" }

/**
 * The avatar photo saved in the cache folder, downloading it the first time. Null while it downloads,
 * when there is no photo, or when it can't be fetched (then the initials show).
 */
@Composable
private fun rememberAvatarFile(url: String?): File? {
    val context = LocalContext.current.applicationContext
    val file by produceState<File?>(null, url) {
        value = if (url.isNullOrBlank()) null else AvatarFiles.get(context, url)
    }
    return file
}

/** Avatar photos kept in the cache folder so they show offline too. Coil here has no network loader. */
private object AvatarFiles {
    /** url -> when fetching it last failed; tried again after a few minutes. */
    private val failed = ConcurrentHashMap<String, Long>()

    suspend fun get(context: Context, url: String): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "avatars").apply { mkdirs() }
        val file = File(dir, sha1(url) + ".img")
        if (file.length() > 0) return@withContext file
        val now = System.currentTimeMillis()
        if (!url.startsWith("https://") || (failed[url] ?: 0L) > now - RETRY_MS) return@withContext null
        runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            try {
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                val tmp = File(dir, file.name + ".part")
                conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (!tmp.renameTo(file)) error("rename failed")
            } finally {
                conn.disconnect()
            }
            file
        }.getOrElse { failed[url] = now; null }
    }

    private const val RETRY_MS = 5 * 60_000L

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
