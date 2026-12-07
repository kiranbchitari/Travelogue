package com.travelogue.app.data.sync

import androidx.room.withTransaction
import com.travelogue.app.core.storage.MediaStorage
import com.travelogue.app.data.db.AppDatabase
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class TripPerson(
    @SerialName("user_id") val userId: String,
    val role: String,
    val email: String? = null,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
) {
    val isOwner get() = role == "owner"
    val isViewer get() = role == TripMember.ROLE_VIEWER
    val displayName get() = fullName?.takeIf { it.isNotBlank() } ?: email.orEmpty()
}

@Serializable
data class SentInvite(
    val id: String,
    val email: String,
    @SerialName("created_at") val createdAt: String,
    val role: String = TripMember.ROLE_EDITOR,
)

/** Where an invite link leads, shown before joining. */
@Serializable
data class InviteLinkInfo(
    @SerialName("trip_id") val tripId: String,
    @SerialName("trip_name") val tripName: String,
    val destination: String = "",
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
    val role: String = TripMember.ROLE_EDITOR,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("already_member") val alreadyMember: Boolean = false,
)

/** Who last changed a row, when it was someone else. */
data class LastEdit(val name: String, val at: java.time.Instant)

@Serializable
data class ReceivedInvite(
    val id: String,
    @SerialName("trip_id") val tripId: String,
    @SerialName("trip_name") val tripName: String,
    val destination: String = "",
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("invited_by_email") val invitedByEmail: String? = null,
    val role: String = TripMember.ROLE_EDITOR,
) {
    val inviter get() = invitedByName?.takeIf { it.isNotBlank() } ?: invitedByEmail.orEmpty()
}

/**
 * Sharing a trip: invite people by their Google account's email, see who is on a trip, accept or
 * decline invitations, remove someone, or leave. Everything goes straight to Supabase; RLS decides
 * what each person may do.
 */
class CollaborationRepository(
    private val supabase: SupabaseClient,
    private val db: AppDatabase,
    private val media: MediaStorage,
    private val sync: SyncManager,
    private val engine: SyncEngine,
    private val accounts: AccountRepository,
    val shared: SharedTrips,
) {
    private val dao = db.syncDao()

    fun observeTripSync(tripId: Long): Flow<SyncRow?> = dao.observeTripRow(tripId)

    // ------------------------------------------------------------------------------------------
    // What screens show about shared trips (works offline, from the last sync)
    // ------------------------------------------------------------------------------------------

    /** Everyone on the trip, owner first. Empty for trips that were never synced. */
    fun members(tripId: Long): Flow<List<TripMember>> = shared.members(tripId)

    /** Local trip id -> people, for trip cards. */
    val membersByTrip: StateFlow<Map<Long, List<TripMember>>> get() = shared.membersByTrip

    /** False only when the signed-in user is a viewer of this trip. */
    fun canEdit(tripId: Long): Flow<Boolean> = combine(shared.members(tripId), accounts.account) { people, a ->
        a == null || people.firstOrNull { it.userId == a.id }?.canEdit ?: true
    }.distinctUntilChanged()

    /**
     * For one table of a trip: local key -> first name of whoever added the row, only for rows other
     * people added on a trip shared with someone. Use it for "Added by Priya" labels.
     */
    fun addedBy(table: String, tripId: Long): Flow<Map<String, String>> =
        combine(dao.observeAuthors(table, tripId), shared.members(tripId), accounts.account) { authors, people, a ->
            if (people.size < 2 || a == null) return@combine emptyMap()
            val names = people.associate { it.userId to it.firstName }
            authors.mapNotNull { r -> r.createdBy?.takeIf { it != a.id }?.let { uid -> names[uid]?.let { r.localKey to it } } }.toMap()
        }.distinctUntilChanged()

    /** Local keys of rows in [table] still waiting to upload (for an "uploading" badge on photos). */
    fun waitingToUpload(table: String, tripId: Long): Flow<Set<String>> =
        dao.observeWaitingKeys(table, tripId).map { it.toSet() }.distinctUntilChanged()

    /** Who last changed a row, when that was someone other than the signed-in user. */
    suspend fun lastEdit(table: String, localKey: String): LastEdit? {
        val me = accounts.currentUserId ?: return null
        val row = dao.row(table, localKey) ?: return null
        val by = row.updatedBy?.takeIf { it != me } ?: return null
        val at = row.remoteModifiedAt?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: return null
        val tripId = row.tripId ?: return null
        val name = shared.membersByTrip.value[tripId]?.firstOrNull { it.userId == by }?.firstName ?: return null
        return LastEdit(name, at)
    }

    /** Notices about shared trips that went away, newest last. */
    val notices: Flow<List<TripNotice>> get() = shared.notices

    suspend fun dismissNotice(id: String) = shared.dismissNotice(id)

    /** A trip's Recent activity, newest first. */
    fun activity(tripId: Long): Flow<List<ActivityEntry>> = shared.activity(tripId)

    /** Local trip id -> things other people added since it was last opened. */
    val unseenActivity: StateFlow<Map<Long, Int>> get() = shared.unseen

    suspend fun activitySeenAt(tripId: Long): Long = shared.seenAt(tripId)

    suspend fun markActivitySeen(tripId: Long) = shared.markSeen(tripId)

    /** Every shared trip's activity, newest first: what the Notifications screen lists. */
    val allActivity: StateFlow<List<ActivityEntry>> get() = shared.activity

    /** Local trip id -> when its activity was last looked at. */
    val activitySeen: StateFlow<Map<Long, Long>> get() = shared.seen

    suspend fun markAllActivitySeen() = shared.markAllSeen()

    /** Lines opened one at a time from the Notifications list, by [ActivityEntry.key]. */
    val activityRead: StateFlow<Set<String>> get() = shared.read

    /** Whether a line of activity is still new to the user. */
    fun isActivityUnread(e: ActivityEntry, seenAt: Map<Long, Long>, read: Set<String>) = shared.isUnread(e, seenAt, read)

    /** One line was opened from the Notifications list; the rest of its trip's lines stay new. */
    suspend fun markActivityRead(e: ActivityEntry) = shared.markRead(e)

    /** Pending invitations, plus which of them this phone hasn't seen before. */
    suspend fun checkNewInvites(): List<ReceivedInvite> {
        val invites = myInvites()
        val fresh = shared.newInvites(invites.map { it.id })
        return invites.filter { it.id in fresh }
    }

    /** The local id of a trip by its server id, once it has arrived on this phone. */
    suspend fun localTripId(tripRemoteId: String): Long? = dao.rowByRemote("trips", tripRemoteId)?.localKey?.toLongOrNull()

    /** The trip's id on the server, pushing it first if it has never been synced. */
    suspend fun ensureTripOnServer(tripId: Long): String {
        val trip = dao.trip(tripId) ?: error("Trip not found")
        if (!SyncEngine.isUuid(trip.uuid)) error("Sample trips stay on this phone and can't be shared.")
        if (dao.row("trips", tripId.toString())?.remoteId == null || dao.row("trips", tripId.toString())?.dirty == 1) {
            sync.syncNow().getOrThrow()
        }
        return dao.row("trips", tripId.toString())?.remoteId ?: error("The trip has not reached the server yet. Check your connection.")
    }

    suspend fun people(tripRemoteId: String): List<TripPerson> =
        supabase.postgrest.rpc("trip_people", buildJsonObject { put("t", tripRemoteId) }).decodeList()

    suspend fun sentInvites(tripRemoteId: String): List<SentInvite> =
        supabase.from("trip_invites").select { filter { eq("trip_id", tripRemoteId) } }.decodeList()

    suspend fun invite(tripRemoteId: String, email: String, role: String = TripMember.ROLE_EDITOR) {
        val clean = email.trim().lowercase()
        require(EMAIL.matches(clean)) { "That doesn't look like an email address" }
        supabase.from("trip_invites").insert(buildJsonObject {
            put("trip_id", tripRemoteId)
            put("email", clean)
            put("role", role)
        })
    }

    /** The owner changes someone between editor and viewer. */
    suspend fun setRole(tripRemoteId: String, userId: String, role: String) {
        supabase.postgrest.rpc("set_member_role", buildJsonObject {
            put("t", tripRemoteId)
            put("member", userId)
            put("new_role", role)
        })
        sync.requestSync()
    }

    /** A fresh invite link code for the trip; older links with the same role stop working. */
    suspend fun createInviteLink(tripRemoteId: String, role: String = TripMember.ROLE_EDITOR): String =
        supabase.postgrest.rpc("create_invite_link", buildJsonObject {
            put("t", tripRemoteId)
            put("link_role", role)
        }).decodeAs<String>()

    /** Turns off every invite link of the trip. */
    suspend fun turnOffInviteLinks(tripRemoteId: String) {
        supabase.from("trip_invite_links").delete { filter { eq("trip_id", tripRemoteId) } }
    }

    /** What a link leads to, or null if it expired or was turned off. */
    suspend fun inviteLinkInfo(code: String): InviteLinkInfo? =
        supabase.postgrest.rpc("invite_link_info", buildJsonObject { put("link", code) }).decodeList<InviteLinkInfo>().firstOrNull()

    /** Joins by link, syncs, and returns the trip's local id once it is on this phone. */
    suspend fun joinByLink(code: String): Long? {
        val remote = supabase.postgrest.rpc("join_by_link", buildJsonObject { put("link", code) }).decodeAs<String>()
        sync.syncNow()
        return localTripId(remote)
    }

    suspend fun cancelInvite(inviteId: String) {
        supabase.from("trip_invites").delete { filter { eq("id", inviteId) } }
    }

    suspend fun removePerson(tripRemoteId: String, userId: String) {
        supabase.from("trip_members").delete {
            filter {
                eq("trip_id", tripRemoteId)
                eq("user_id", userId)
            }
        }
    }

    suspend fun myInvites(): List<ReceivedInvite> = supabase.postgrest.rpc("my_pending_invites").decodeList()

    /** Accepts, syncs, and returns the trip's local id once it is on this phone. */
    suspend fun accept(invite: ReceivedInvite): Long? {
        supabase.postgrest.rpc("accept_invite", buildJsonObject { put("invite_id", invite.id) })
        sync.syncNow()
        return localTripId(invite.tripId)
    }

    /** Names of trips this user owns that other people are on (deleting the account deletes them for everyone). */
    suspend fun ownedSharedTripNames(): List<String> {
        val me = accounts.currentUserId ?: return emptyList()
        return shared.membersByTrip.value.filter { (_, people) -> people.size > 1 && people.any { it.userId == me && it.isOwner } }
            .keys.mapNotNull { dao.trip(it)?.name }
    }

    suspend fun decline(invite: ReceivedInvite) = cancelInvite(invite.id)

    /** Leaves someone else's trip: it disappears from this phone, and stays for everyone else. */
    suspend fun leave(tripId: Long, tripRemoteId: String) {
        supabase.postgrest.rpc("leave_trip", buildJsonObject { put("t", tripRemoteId) })
        val trip = dao.trip(tripId) ?: return
        db.withTransaction {
            dao.setState(SyncState(SyncEngine.KEY_APPLYING, "1"))
            try {
                db.openHelper.writableDatabase.execSQL("DELETE FROM trips WHERE id = ?", arrayOf<Any>(tripId))
                dao.forgetTrip(tripId)
            } finally {
                dao.setState(SyncState(SyncEngine.KEY_APPLYING, "0"))
            }
        }
        media.deleteTripMedia(trip.uuid)
    }

    /**
     * Deletes everything on this phone and, through the next sync, in the signed-in account. The
     * user stays signed in. Every row is deleted the way a single delete is, so each one is recorded
     * and sync removes it from the account: the user's own trips go for everyone they were shared
     * with, and a trip someone else owns is left, not deleted (the engine does that for any trip
     * removed here). Works offline; the account catches up when the phone is back online.
     *
     * Wiping the tables instead would not do: with nothing recorded as deleted, the next sync
     * downloads the whole account again.
     */
    suspend fun deleteEverything() {
        db.withTransaction {
            val sql = db.openHelper.writableDatabase
            // Trips take their expenses, plans, photos and documents with them (cascade).
            listOf("trips", "travellers", "expense_categories", "holidays", "tags").forEach { sql.execSQL("DELETE FROM `$it`") }
        }
        media.deleteAllMedia()
        sync.requestSync()
    }

    /**
     * Deletes the signed-in account: the files of trips they own, then (by cascade on the server) those
     * trips, their memberships and their own rows. Trips stay on this phone. Required by Google Play.
     */
    suspend fun deleteAccount() {
        val uid = accounts.currentUserId ?: error("Not signed in")
        for (row in dao.syncedTrips()) {
            if (row.owner == null || row.owner == uid) row.remoteId?.let { runCatching { engine.purgeTripFolder(it) } }
        }
        supabase.postgrest.rpc("delete_my_account")
        db.withTransaction {
            dao.clearState()
            dao.resetAllRows()
            dao.dropTombstones()
            dao.clearAliases()
            dao.clearFiles()
            dao.clearFileDeletes()
        }
        accounts.signOut()
    }

    companion object {
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
