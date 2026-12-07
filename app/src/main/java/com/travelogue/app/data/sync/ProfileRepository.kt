package com.travelogue.app.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.util.UUID

/** The signed-in user's profile: what Google sent, and what they chose themselves. */
@Serializable
data class Profile(
    val id: String,
    val email: String = "",
    @SerialName("full_name") val googleName: String = "",
    @SerialName("avatar_url") val googlePhoto: String = "",
    @SerialName("display_name") val displayName: String = "",
    val phone: String = "",
    @SerialName("photo_url") val photoUrl: String = "",
) {
    /** The name other people see. */
    val name get() = displayName.ifBlank { googleName.ifBlank { email.substringBefore('@') } }

    /** The photo other people see, or null for initials. */
    val photo get() = photoUrl.ifBlank { googlePhoto }.ifBlank { null }

    val initials get() = name.split(' ', '.', '_').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifBlank { "?" }

    val hasCustomPhoto get() = photoUrl.isNotBlank()
}

/**
 * Reads and changes the signed-in user's row in `profiles` (name, phone, photo). The last copy is kept
 * in sync_state so the profile shows offline. Photos go to the public `avatars` bucket as small WebP
 * squares under the user's own folder, which RLS lets only them write.
 */
class ProfileRepository(
    private val supabase: SupabaseClient,
    private val dao: SyncDao,
    private val accounts: AccountRepository,
    private val context: Context,
    scope: CoroutineScope,
) {
    private val json = SupabaseBackend.json
    private val avatars get() = supabase.storage.from(BUCKET)

    /** The signed-in user's profile; null while signed out or before it has ever loaded. */
    val profile: StateFlow<Profile?> = combine(dao.observeState(KEY), accounts.account) { raw, account ->
        val cached = raw?.let { runCatching { json.decodeFromString(Profile.serializer(), it) }.getOrNull() }
        when {
            account == null -> null
            cached?.id == account.id -> cached
            // Not loaded yet: what the sign-in itself says.
            else -> Profile(account.id, account.email, account.name, account.avatarUrl.orEmpty())
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Loads the profile from the server (after sign-in, when the profile screen opens). */
    suspend fun refresh(): Profile? {
        val uid = accounts.currentUserId ?: return null
        val p = supabase.from("profiles").select { filter { eq("id", uid) } }.decodeSingleOrNull<Profile>() ?: return null
        cache(p)
        return p
    }

    suspend fun save(displayName: String, phone: String) {
        val uid = accounts.currentUserId ?: error("Sign in first")
        supabase.from("profiles").update(
            buildJsonObject {
                put("display_name", displayName.trim())
                put("phone", phone.trim())
            },
        ) { filter { eq("id", uid) } }
        refresh()
    }

    /** Makes [uri] the profile photo: a 512 px square WebP, replacing any earlier one. */
    suspend fun setPhoto(uri: Uri) {
        val uid = accounts.currentUserId ?: error("Sign in first")
        val bytes = withContext(Dispatchers.Default) { squareWebp(uri) } ?: error("That picture couldn't be opened")
        val path = "$uid/${UUID.randomUUID()}.webp"
        avatars.upload(path, bytes) {
            upsert = false
            contentType = ContentType("image", "webp")
        }
        val old = profile.value?.photoUrl
        supabase.from("profiles").update(buildJsonObject { put("photo_url", avatars.publicUrl(path)) }) { filter { eq("id", uid) } }
        old?.let(::pathOf)?.let { runCatching { avatars.delete(it) } }
        refresh()
    }

    /** Goes back to the Google photo (or initials when there is none). */
    suspend fun removePhoto() {
        val uid = accounts.currentUserId ?: error("Sign in first")
        val old = profile.value?.photoUrl
        supabase.from("profiles").update(buildJsonObject { put("photo_url", "") }) { filter { eq("id", uid) } }
        old?.let(::pathOf)?.let { runCatching { avatars.delete(it) } }
        refresh()
    }

    /** Removes the user's uploaded photos (before deleting the account). */
    suspend fun deletePhotos() {
        val uid = accounts.currentUserId ?: return
        val names = runCatching { avatars.list(uid).map { "$uid/${it.name}" } }.getOrDefault(emptyList())
        if (names.isNotEmpty()) runCatching { avatars.delete(names) }
    }

    private suspend fun cache(p: Profile) {
        dao.setState(SyncState(KEY, json.encodeToString(Profile.serializer(), p)))
    }

    /** "…/storage/v1/object/public/avatars/<uid>/<file>.webp" -> "<uid>/<file>.webp". */
    private fun pathOf(url: String): String? = url.substringAfter("/object/public/$BUCKET/", "").ifBlank { null }

    private fun squareWebp(uri: Uri): ByteArray? {
        val bitmap = decode(uri) ?: return null
        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
        val scaled = if (side > SIZE) Bitmap.createScaledBitmap(square, SIZE, SIZE, true) else square
        val out = ByteArrayOutputStream(64 * 1024)
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        scaled.compress(format, 85, out)
        listOf(bitmap, square, scaled).distinct().forEach { it.recycle() }
        return out.toByteArray()
    }

    private fun decode(uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder turns camera photos the right way up itself.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val short = minOf(info.size.width, info.size.height)
                if (short > SIZE * 2) {
                    val s = SIZE * 2f / short
                    decoder.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIZE) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
    }.getOrNull()

    companion object {
        private const val KEY = "profile"
        private const val BUCKET = "avatars"
        private const val SIZE = 512

        /** Loose check: digits with an optional +, spaces, dashes, dots and brackets; 7 to 15 digits. */
        fun phoneError(phone: String): String? {
            val p = phone.trim()
            if (p.isEmpty()) return null
            if (!Regex("^[0-9+() .-]+$").matches(p)) return "Use digits, spaces and an optional + only"
            val digits = p.count { it.isDigit() }
            if (digits < 7 || digits > 15) return "That doesn't look like a full phone number"
            if (p.length > 24) return "That's too long for a phone number"
            return null
        }
    }
}
