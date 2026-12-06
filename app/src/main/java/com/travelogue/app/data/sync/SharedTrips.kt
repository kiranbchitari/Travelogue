package com.travelogue.app.data.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One person on one trip, as `my_trip_people()` returns it. */
@Serializable
data class TripMember(
    @SerialName("trip_id") val tripId: String,
    @SerialName("user_id") val userId: String,
    val role: String,
    val email: String? = null,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
) {
    val isOwner get() = role == ROLE_OWNER
    val canEdit get() = role != ROLE_VIEWER
    val displayName get() = fullName?.takeIf { it.isNotBlank() } ?: email?.substringBefore('@').orEmpty()
    val firstName get() = displayName.substringBefore(' ').ifBlank { displayName }
    val initials get() = displayName.split(' ', '.', '_').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifBlank { "?" }

    companion object {
        const val ROLE_OWNER = "owner"
        const val ROLE_EDITOR = "editor"
        const val ROLE_VIEWER = "viewer"
    }
}

/** Something about a shared trip the user should hear about once: removed from it, or it was deleted. */
@Serializable
data class TripNotice(
    val id: String,
    val tripName: String,
    /** [REMOVED] or [DELETED]. */
    val reason: String,
    val at: Long,
) {
    val message get() = when (reason) {
        DELETED -> "“$tripName” was deleted by its owner, so it was removed from this phone."
        else -> "You were removed from “$tripName”, so it was taken off this phone."
    }

    companion object {
        const val REMOVED = "removed"
        const val DELETED = "deleted"
    }
}

/** New things other people added to a shared trip during one sync, for a notification. */
data class TripActivity(
    val tripId: Long,
    val tripName: String,
    /** Display names of who added them. */
    val people: List<String>,
    /** Table name -> how many rows were added. */
    val added: Map<String, Int>,
)

/**
 * What the phone knows about the people on its shared trips: who is on each trip (kept in sync_state
 * so it works offline) and notices about trips that went away. Filled by [SyncEngine] on each sync.
 */
class SharedTrips(private val dao: SyncDao, scope: CoroutineScope) {
    private val json = SupabaseBackend.json
    private val membersSerializer = ListSerializer(TripMember.serializer())
    private val noticesSerializer = ListSerializer(TripNotice.serializer())

    /** Trip remote id -> people on it. */
    val membersByRemote: StateFlow<Map<String, List<TripMember>>> = dao.observeState(KEY_PEOPLE)
        .map { raw -> raw?.let { runCatching { json.decodeFromString(membersSerializer, it) }.getOrNull() }.orEmpty().groupBy { it.tripId } }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Local trip id -> people on it (only trips that reached the server). */
    val membersByTrip: StateFlow<Map<Long, List<TripMember>>> = combine(dao.observeSyncedTrips(), membersByRemote) { rows, byRemote ->
        rows.mapNotNull { r -> r.localKey.toLongOrNull()?.let { id -> byRemote[r.remoteId]?.let { id to it } } }.toMap()
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val notices: Flow<List<TripNotice>> = dao.observeState(KEY_NOTICES)
        .map { raw -> raw?.let { runCatching { json.decodeFromString(noticesSerializer, it) }.getOrNull() }.orEmpty() }
        .distinctUntilChanged()

    fun members(tripId: Long): Flow<List<TripMember>> = membersByTrip.map { it[tripId].orEmpty() }.distinctUntilChanged()

    suspend fun saveMembers(members: List<TripMember>) {
        dao.setState(SyncState(KEY_PEOPLE, json.encodeToString(membersSerializer, members)))
    }

    suspend fun addNotice(notice: TripNotice) {
        val now = currentNotices()
        if (now.any { it.id == notice.id }) return
        dao.setState(SyncState(KEY_NOTICES, json.encodeToString(noticesSerializer, (now + notice).takeLast(10))))
    }

    suspend fun dismissNotice(id: String) {
        dao.setState(SyncState(KEY_NOTICES, json.encodeToString(noticesSerializer, currentNotices().filterNot { it.id == id })))
    }

    private suspend fun currentNotices(): List<TripNotice> =
        dao.state(KEY_NOTICES)?.let { runCatching { json.decodeFromString(noticesSerializer, it) }.getOrNull() }.orEmpty()

    companion object {
        const val KEY_PEOPLE = "people"
        const val KEY_NOTICES = "notices"
    }
}
