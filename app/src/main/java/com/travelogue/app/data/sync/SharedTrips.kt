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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** One person on one trip, as `my_trip_people()` returns it. */
@Serializable
data class TripMember(
    @SerialName("trip_id") val tripId: String,
    @SerialName("user_id") val userId: String,
    val role: String,
    val email: String? = null,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    /** Shown to people on the same trip; empty when they haven't added one. */
    val phone: String? = null,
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

/**
 * One line of a trip's activity: "Priya added 3 photos", "Rahul joined the trip". Kept on the phone
 * (sync_state) for the trip's Recent activity list and the "3 new" badges on trip cards.
 */
@Serializable
data class ActivityEntry(
    val tripId: Long,
    val userId: String,
    /** The person's name when it happened, in case they later leave the trip. */
    val name: String,
    /** A synced table name, or [JOINED] / [LEFT]. */
    val table: String,
    val count: Int,
    val at: Long,
) {
    /**
     * Names this line as it stands now. When the person adds more and the line grows ("2 photos"
     * becomes "5 photos") its time moves, so the key changes and the line counts as new again.
     */
    val key get() = "$tripId:$userId:$table:$at"

    companion object {
        const val JOINED = "joined"
        const val LEFT = "left"
    }
}

/** What other people did on one shared trip during one sync, for a notification. */
data class TripActivity(
    val tripId: Long,
    val tripName: String,
    /** First name -> (table, [ActivityEntry.JOINED] or [ActivityEntry.LEFT]) -> how many. */
    val byPerson: Map<String, Map<String, Int>>,
) {
    /** "Priya added 3 photos · Rahul joined the trip". */
    val text get() = byPerson.entries.joinToString(" · ") { (name, what) -> describeActivity(name, what) }
}

/** "Priya added 3 photos and a place", "Priya joined the trip and added a photo", "Rahul left the trip". */
fun describeActivity(name: String, what: Map<String, Int>): String {
    val added = what.filterKeys { it != ActivityEntry.JOINED && it != ActivityEntry.LEFT }
        .entries.sortedByDescending { it.value }.map { (table, n) -> describeItems(table, n) }
    val list = when (added.size) {
        0 -> ""
        1 -> added[0]
        else -> added.dropLast(1).joinToString(", ") + " and " + added.last()
    }
    return when {
        ActivityEntry.LEFT in what -> "$name is no longer on the trip"
        ActivityEntry.JOINED in what && list.isNotEmpty() -> "$name joined the trip and added $list"
        ActivityEntry.JOINED in what -> "$name joined the trip"
        else -> "$name added $list"
    }
}

/** "a photo", "3 photos". */
fun describeItems(table: String, n: Int): String {
    val (one, many) = when (table) {
        "trip_photos" -> "a photo" to "photos"
        "places" -> "a place" to "places"
        "diary_entries" -> "a diary entry" to "diary entries"
        "expenses" -> "an expense" to "expenses"
        "hotels" -> "a stay" to "stays"
        "bookings" -> "a booking" to "bookings"
        "itinerary_activities" -> "a plan" to "plans"
        "documents" -> "a document" to "documents"
        else -> "an item" to "items"
    }
    return if (n == 1) one else "$n $many"
}

/**
 * What the phone knows about the people on its shared trips: who is on each trip (kept in sync_state
 * so it works offline) and notices about trips that went away. Filled by [SyncEngine] on each sync.
 */
class SharedTrips(private val dao: SyncDao, scope: CoroutineScope) {
    private val json = SupabaseBackend.json
    private val membersSerializer = ListSerializer(TripMember.serializer())
    private val noticesSerializer = ListSerializer(TripNotice.serializer())
    private val activitySerializer = ListSerializer(ActivityEntry.serializer())
    private val seenSerializer = MapSerializer(String.serializer(), Long.serializer())
    private val idsSerializer = ListSerializer(String.serializer())
    private val writes = Mutex()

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

    /** Every trip's activity, newest first. */
    val activity: StateFlow<List<ActivityEntry>> = dao.observeState(KEY_ACTIVITY)
        .map { raw -> decodeActivity(raw).sortedByDescending { it.at } }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Local trip id -> when its activity was last looked at. */
    val seen: StateFlow<Map<Long, Long>> = dao.observeState(KEY_SEEN)
        .map { raw -> decodeSeen(raw) }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Lines opened one at a time from the Notifications list, by [ActivityEntry.key]. */
    val read: StateFlow<Set<String>> = dao.observeState(KEY_READ)
        .map { raw -> decodeIds(raw).toSet() }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Whether a line is still new: it came after the trip was last opened and wasn't opened by itself. */
    fun isUnread(e: ActivityEntry, seenAt: Map<Long, Long>, read: Set<String>) = e.at > (seenAt[e.tripId] ?: 0L) && e.key !in read

    /** Local trip id -> how many things other people added that haven't been looked at. */
    val unseen: StateFlow<Map<Long, Int>> = combine(activity, seen, read) { all, seenAt, read ->
        all.filter { isUnread(it, seenAt, read) && it.table != ActivityEntry.LEFT }
            .groupBy { it.tripId }
            .mapValues { (_, list) -> list.sumOf { if (it.table == ActivityEntry.JOINED) 1 else it.count } }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyMap())

    fun activity(tripId: Long): Flow<List<ActivityEntry>> = activity.map { all -> all.filter { it.tripId == tripId } }.distinctUntilChanged()

    suspend fun seenAt(tripId: Long): Long = decodeSeen(dao.state(KEY_SEEN))[tripId] ?: 0L

    suspend fun markSeen(tripId: Long) = writes.withLock {
        val now = decodeSeen(dao.state(KEY_SEEN)) + (tripId to System.currentTimeMillis())
        dao.setState(SyncState(KEY_SEEN, json.encodeToString(seenSerializer, now.mapKeys { it.key.toString() })))
    }

    /** Every trip's activity counts as looked at from now ("Mark all read"). */
    suspend fun markAllSeen() = writes.withLock {
        val at = System.currentTimeMillis()
        val now = decodeSeen(dao.state(KEY_SEEN)) + decodeActivity(dao.state(KEY_ACTIVITY)).map { it.tripId }.distinct().associateWith { at }
        dao.setState(SyncState(KEY_SEEN, json.encodeToString(seenSerializer, now.mapKeys { it.key.toString() })))
    }

    /**
     * One line was opened from the Notifications list: it is no longer new, while the rest of its
     * trip's lines stay as they were. Lines the trip's own "last opened" time already covers are
     * dropped from the list here, so it never grows past what is still new.
     */
    suspend fun markRead(e: ActivityEntry) = writes.withLock {
        val seenAt = decodeSeen(dao.state(KEY_SEEN))
        val stillNew = decodeActivity(dao.state(KEY_ACTIVITY)).filter { it.at > (seenAt[it.tripId] ?: 0L) }.map { it.key }.toSet()
        val now = (decodeIds(dao.state(KEY_READ)).filter { it in stillNew } + e.key).distinct()
        dao.setState(SyncState(KEY_READ, json.encodeToString(idsSerializer, now)))
    }

    /**
     * Adds a sync's worth of activity. Something the same person added to the same part of the trip
     * within the last hour joins the earlier line ("added 2 photos" becomes "added 5 photos").
     */
    suspend fun addActivity(entries: List<ActivityEntry>) {
        if (entries.isEmpty()) return
        writes.withLock {
            val list = decodeActivity(dao.state(KEY_ACTIVITY)).toMutableList()
            for (e in entries) {
                val i = list.indexOfLast {
                    it.tripId == e.tripId && it.userId == e.userId && it.table == e.table &&
                        it.table != ActivityEntry.JOINED && it.table != ActivityEntry.LEFT && e.at - it.at < MERGE_WINDOW
                }
                if (i >= 0) {
                    list[i] = list[i].copy(count = list[i].count + e.count, at = e.at, name = e.name)
                } else {
                    list += e
                }
            }
            val kept = list.sortedBy { it.at }.takeLast(MAX_ACTIVITY)
            dao.setState(SyncState(KEY_ACTIVITY, json.encodeToString(activitySerializer, kept)))
        }
    }

    /** Remembers the pending invitations and returns the ids not seen before (to notify about). */
    suspend fun newInvites(ids: List<String>): Set<String> = writes.withLock {
        val before = dao.state(KEY_INVITES_SEEN)?.let { runCatching { json.decodeFromString(idsSerializer, it) }.getOrNull() }.orEmpty().toSet()
        dao.setState(SyncState(KEY_INVITES_SEEN, json.encodeToString(idsSerializer, ids)))
        ids.toSet() - before
    }

    private fun decodeActivity(raw: String?): List<ActivityEntry> =
        raw?.let { runCatching { json.decodeFromString(activitySerializer, it) }.getOrNull() }.orEmpty()

    private fun decodeIds(raw: String?): List<String> =
        raw?.let { runCatching { json.decodeFromString(idsSerializer, it) }.getOrNull() }.orEmpty()

    private fun decodeSeen(raw: String?): Map<Long, Long> =
        raw?.let { runCatching { json.decodeFromString(seenSerializer, it) }.getOrNull() }.orEmpty()
            .mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()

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

    /** Notices about trips the user is on again (rejoined after being removed) no longer apply. */
    suspend fun dropNoticesFor(tripRemoteIds: Set<String>) {
        val now = currentNotices()
        val kept = now.filterNot { it.id.substringBefore(':') in tripRemoteIds }
        if (kept.size != now.size) dao.setState(SyncState(KEY_NOTICES, json.encodeToString(noticesSerializer, kept)))
    }

    private suspend fun currentNotices(): List<TripNotice> =
        dao.state(KEY_NOTICES)?.let { runCatching { json.decodeFromString(noticesSerializer, it) }.getOrNull() }.orEmpty()

    companion object {
        const val KEY_PEOPLE = "people"
        const val KEY_NOTICES = "notices"
        const val KEY_ACTIVITY = "activity"
        const val KEY_SEEN = "activity_seen"
        const val KEY_READ = "activity_read"
        const val KEY_INVITES_SEEN = "invites_seen"
        private const val MAX_ACTIVITY = 300
        private const val MERGE_WINDOW = 60 * 60_000L
    }
}
