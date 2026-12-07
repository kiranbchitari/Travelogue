package com.travelogue.app.data.sync

import android.util.Log
import androidx.room.withTransaction
import com.travelogue.app.core.storage.MediaDownloads
import com.travelogue.app.core.storage.MediaStorage
import com.travelogue.app.data.db.AppDatabase
import com.travelogue.app.data.db.entity.TripEntity
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Moves changes between the phone's Room database and Supabase.
 *
 * Push: rows the triggers marked dirty are sent parent-first as upserts (deletions as soft deletes),
 * with their photos shrunk and uploaded to Storage right after. Pull: rows changed on the server since the
 * last cursor are applied with the triggers quiet. Conflicts resolve as last write wins per row
 * (only a trip's owner can delete or restore the trip itself). Sample ("demo-") trips never leave the phone.
 */
class SyncEngine(
    private val supabase: SupabaseClient,
    private val db: AppDatabase,
    private val media: MediaStorage,
    private val shared: SharedTrips,
    /** False while photos should wait (Wi-Fi only is on and the network is metered). */
    private val allowDownloads: suspend () -> Boolean = { true },
) {
    /** Photos and files still to download, and whether they are waiting for Wi-Fi. */
    data class Downloads(val remaining: Int = 0, val waitingForWifi: Boolean = false)

    private val _downloads = MutableStateFlow(Downloads())
    val downloads: StateFlow<Downloads> = _downloads

    // What other people did since the last takeActivity(): trip id -> user id -> (table or joined/left -> count).
    private var collecting = false
    private val added = mutableMapOf<Long, MutableMap<String, MutableMap<String, Int>>>()
    // Names of people seen on trips, so someone who left can still be named.
    private val names = mutableMapOf<String, String>()
    // Trips where this user is a viewer and tried to change something: put back as the server has them.
    private val restore = mutableSetOf<String>()

    private val dao = db.syncDao()
    private val json = SupabaseBackend.json
    private val bucket get() = supabase.storage.from(SupabaseBackend.BUCKET)

    @Serializable private data class Stamp(val id: String, @SerialName("modified_at") val modifiedAt: String, val deleted: Boolean = false)
    @Serializable private data class Membership(@SerialName("trip_id") val tripId: String)

    /** One full round: push local changes, pick up trips joined or left, pull, fetch missing files. */
    suspend fun sync(uid: String): Unit = withContext(Dispatchers.IO) {
        prepareAccount(uid)
        val errors = mutableListOf<Throwable>()
        runCatching { refreshPeople(uid) }.onFailure { errors += it; Log.w(TAG, "people", it) }
        restore.clear()
        for (t in SYNC_TABLES) runCatching { push(t, uid) }.onFailure { errors += it; Log.w(TAG, "push ${t.name}", it) }
        runCatching { pushFileDeletes() }.onFailure { errors += it }
        for (trip in restore.toList()) runCatching { fetchWholeTrip(trip, uid) }.onFailure { Log.w(TAG, "restore $trip", it) }
        runCatching { reconcileTrips(uid) }.onFailure { errors += it; Log.w(TAG, "trips", it) }
        for (t in SYNC_TABLES) runCatching { pull(t, uid) }.onFailure { errors += it; Log.w(TAG, "pull ${t.name}", it) }
        runCatching { downloadMissingFiles() }.onFailure { errors += it; Log.w(TAG, "files", it) }
        errors.firstOrNull()?.let { throw it }
        Unit
    }

    /** Everyone on every trip this user is on, kept for avatars, "Added by" and roles. */
    private suspend fun refreshPeople(uid: String) {
        val before = shared.membersByRemote.value
        val now = supabase.postgrest.rpc("my_trip_people").decodeList<TripMember>()
        shared.saveMembers(now)
        shared.dropNoticesFor(now.mapTo(mutableSetOf()) { it.tripId })
        (before.values.flatten() + now).forEach { names[it.userId] = it.firstName.ifBlank { "Someone" } }
        if (before.isEmpty()) return // First look on this phone: nothing to compare with.
        for ((remote, people) in now.groupBy { it.tripId }) {
            val old = before[remote] ?: continue // A trip this user just joined: everyone is "new".
            val tripId = dao.rowByRemote("trips", remote)?.localKey?.toLongOrNull() ?: continue
            val oldIds = old.map { it.userId }.toSet()
            val newIds = people.map { it.userId }.toSet()
            (newIds - oldIds - uid).forEach { record(tripId, it, ActivityEntry.JOINED) }
            (oldIds - newIds - uid).forEach { record(tripId, it, ActivityEntry.LEFT) }
        }
    }

    private fun record(tripId: Long, userId: String, what: String) {
        added.getOrPut(tripId) { mutableMapOf() }.getOrPut(userId) { mutableMapOf() }.merge(what, 1, Int::plus)
    }

    private fun myRole(tripRemoteId: String?, uid: String): String? =
        tripRemoteId?.let { shared.membersByRemote.value[it] }?.firstOrNull { it.userId == uid }?.role

    /**
     * What other people did on shared trips since the last call: saved to the trips' activity lists,
     * and returned for a notification.
     */
    suspend fun takeActivity(): List<TripActivity> {
        val members = shared.membersByTrip.value
        val now = System.currentTimeMillis()
        val entries = mutableListOf<ActivityEntry>()
        val out = added.mapNotNull { (tripId, byUser) ->
            val tripName = dao.trip(tripId)?.name ?: return@mapNotNull null
            val byPerson = linkedMapOf<String, MutableMap<String, Int>>()
            for ((userId, counts) in byUser) {
                val name = members[tripId]?.firstOrNull { it.userId == userId }?.firstName?.ifBlank { null }
                    ?: names[userId] ?: "Someone"
                counts.forEach { (what, n) -> entries += ActivityEntry(tripId, userId, name, what, n, now) }
                val mine = byPerson.getOrPut(name) { mutableMapOf() }
                counts.forEach { (what, n) -> mine.merge(what, n, Int::plus) }
            }
            TripActivity(tripId, tripName, byPerson)
        }
        added.clear()
        shared.addActivity(entries)
        return out
    }

    /** A different account than last time: this phone's data becomes the new account's data. */
    private suspend fun prepareAccount(uid: String) {
        val last = dao.state(KEY_UID)
        if (last == uid) return
        if (last != null) {
            db.withTransaction {
                dao.dropTombstones()
                dao.resetAllRows()
                dao.clearAliases()
                dao.clearFiles()
                dao.clearFileDeletes()
                dao.clearState()
            }
        }
        dao.setState(SyncState(KEY_UID, uid))
    }

    // ------------------------------------------------------------------------------------------
    // Push
    // ------------------------------------------------------------------------------------------

    private suspend fun <E : Any> push(t: SyncTable<E>, uid: String) {
        val dirty = dao.dirtyRows(t.name)
        if (dirty.isEmpty()) return
        val (allDeletions, changes) = dirty.partition { it.deleted == 1 }
        // A viewer's deletions would be refused: forget them and put the rows back from the server.
        val (refused, deletions) = allDeletions.partition { row ->
            t.scope == Scope.TRIP && t.name != "trips" && row.remoteId != null &&
                myRole(row.tripId?.let { remoteIdOf("trips", it.toString()) }, uid) == TripMember.ROLE_VIEWER
        }
        for (row in refused) {
            dao.forgetDeleted(t.name, row.localKey, row.version)
            dao.forgetAliases(t.name, row.localKey)
            row.tripId?.let { remoteIdOf("trips", it.toString()) }?.let { restore += it }
        }
        pushDeletions(t, deletions, uid)
        if (changes.isEmpty()) return

        val entities = changes.chunked(500).flatMap { dao.(t.load)(it.map(SyncRow::localKey)) }.associateBy(t.key)
        val ready = mutableListOf<Pair<SyncRow, JsonObject>>()
        val filesOf = mutableMapOf<String, List<Pair<String, String?>>>()
        for (row in changes) {
            val e = entities[row.localKey]
            if (e == null) {
                // Gone again before we got here; its delete trigger already queued the deletion.
                dao.markPushed(t.name, row.localKey, row.version, null)
                continue
            }
            if (!syncable(t, row)) {
                dao.markPushed(t.name, row.localKey, row.version, null)
                continue
            }
            val tripRemote = row.tripId?.let { remoteIdOf("trips", it.toString()) }
            if (t.scope == Scope.TRIP && myRole(tripRemote, uid) == TripMember.ROLE_VIEWER) {
                // View-only: the server would refuse it. Put the trip back as the server has it.
                dao.upsertRow(row.copy(dirty = 0, remoteModifiedAt = null))
                tripRemote?.let { restore += it }
                continue
            }
            val payload = runCatching { toRemote(t, e, row, uid) }.onFailure { Log.w(TAG, "prepare ${t.name}", it) }.getOrNull() ?: continue
            ready += row to payload
            if (t.files.isNotEmpty()) {
                val local = json.encodeToJsonElement(t.serializer, e).jsonObject
                val mime = local["mimeType"]?.jsonPrimitive?.contentOrNull
                filesOf[row.localKey] = t.files.mapNotNull { f -> local[f]?.jsonPrimitive?.contentOrNull?.let { it to mime } }
            }
        }
        for (batch in ready.chunked(200)) {
            val stamps = runCatching { upsert(t.name, batch.map { it.second }) }.getOrElse { e ->
                Log.w(TAG, "batch ${t.name}, retrying one by one", e)
                // Find the rows the server refuses; the rest still go up.
                batch.mapNotNull { (_, p) -> runCatching { upsert(t.name, listOf(p)) }.onFailure { Log.w(TAG, "row ${t.name}", it) }.getOrNull() }.flatten()
            }.associateBy { it.id }
            for ((row, payload) in batch) {
                val id = payload["id"]?.jsonPrimitive?.content ?: continue
                val stamp = stamps[id] ?: continue
                // Files go up after their row: Storage only lets members of an existing trip write to its folder.
                // If one fails the row stays waiting, and both are tried again next time.
                val filesOk = filesOf[row.localKey].orEmpty().all { (path, mime) ->
                    runCatching { upload(path, mime) }.onFailure { Log.w(TAG, "upload $path", it) }.getOrDefault(false)
                }
                if (!filesOk) continue
                // Still deleted on the server (only a trip's owner can bring it back): let the pull remove it here.
                dao.markPushed(t.name, row.localKey, row.version, stamp.modifiedAt.takeUnless { stamp.deleted }, uid)
            }
        }
    }

    private suspend fun upsert(table: String, rows: List<JsonObject>): List<Stamp> =
        supabase.from(table).upsert(rows) {
            onConflict = "id"
            select(Columns.list("id", "modified_at", "deleted"))
        }.decodeList<Stamp>()

    private suspend fun pushDeletions(t: SyncTable<*>, rows: List<SyncRow>, uid: String) {
        val (unsent, sent) = rows.partition { it.remoteId == null }
        unsent.forEach { dao.forgetDeleted(t.name, it.localKey, it.version) }
        if (sent.isEmpty()) return
        if (t.name == "trips") {
            for (row in sent) {
                val remote = row.remoteId!!
                if (row.owner == null || row.owner == uid) {
                    supabase.from("trips").update(buildJsonObject { put("deleted", true) }) { filter { eq("id", remote) } }
                    runCatching { purgeTripFolder(remote) }.onFailure { Log.w(TAG, "purge $remote", it) }
                } else {
                    // Someone else's trip: removing it here means leaving it, not deleting it for everyone.
                    supabase.postgrest.rpc("leave_trip", buildJsonObject { put("t", remote) })
                }
                dao.forgetDeleted(t.name, row.localKey, row.version)
                dao.forgetAliases(t.name, row.localKey)
            }
            return
        }
        for (batch in sent.chunked(200)) {
            supabase.from(t.name).update(buildJsonObject { put("deleted", true) }) {
                filter { isIn("id", batch.map { it.remoteId!! }) }
            }
            batch.forEach {
                dao.forgetDeleted(t.name, it.localKey, it.version)
                dao.forgetAliases(t.name, it.localKey)
            }
        }
    }

    /** Sample trips stay on the phone, and so does everything in them. */
    private suspend fun syncable(t: SyncTable<*>, row: SyncRow): Boolean {
        if (t.scope == Scope.USER) return true
        val tripId = row.tripId ?: return false
        val trip = dao.trip(tripId) ?: return false
        return isUuid(trip.uuid)
    }

    /** The row as the server stores it, or null if something it points at has not been synced yet. */
    private suspend fun <E : Any> toRemote(t: SyncTable<E>, e: E, row: SyncRow, uid: String): JsonObject? {
        val local = json.encodeToJsonElement(t.serializer, e).jsonObject
        val out = linkedMapOf<String, JsonElement>()
        for ((k, v) in local) {
            if (k == "id") continue
            if (t.name == "trips" && k == "uuid") continue
            val ref = t.refs.firstOrNull { it.field == k }
            if (ref != null) {
                val lid = v.jsonPrimitive.longOrNull
                val rid = lid?.let { remoteIdOf(ref.parent, it.toString()) }
                if (rid == null && (lid != null || ref.required)) return null
                out[snake(k)] = rid?.let(::JsonPrimitive) ?: JsonNull
                continue
            }
            out[snake(k)] = v
        }
        when (t.name) {
            "expenses" -> {
                out.remove("category_id")
                val cat = local["categoryId"]?.jsonPrimitive?.longOrNull?.let { dao.category(it) }
                out["category_name"] = cat?.name?.let(::JsonPrimitive) ?: JsonNull
                out["category_icon"] = cat?.iconKey?.let(::JsonPrimitive) ?: JsonNull
                out["category_color"] = cat?.color?.let(::JsonPrimitive) ?: JsonNull
            }
            "expense_splits", "diary_entry_tags" -> {
                out["trip_id"] = JsonPrimitive(row.tripId?.let { remoteIdOf("trips", it.toString()) } ?: return null)
                if (t.name == "diary_entry_tags") {
                    out.remove("tag_id")
                    val tag = local["tagId"]?.jsonPrimitive?.longOrNull?.let { dao.tag(it) } ?: return null
                    out["tag_name"] = JsonPrimitive(tag.name)
                }
            }
            "trip_photos", "documents" -> {
                val parent = polymorphicParent(t.name, local["ownerType"]?.jsonPrimitive?.contentOrNull)
                val ownerLocal = local["ownerId"]?.jsonPrimitive?.longOrNull
                out["owner_id"] = if (parent != null && ownerLocal != null) {
                    JsonPrimitive(remoteIdOf(parent, ownerLocal.toString()) ?: return null)
                } else JsonNull
            }
        }
        val remoteId = row.remoteId ?: assignRemoteId(t, e, row, out, uid) ?: return null
        out["id"] = JsonPrimitive(remoteId)
        // Last write wins, also over a deletion (a restored backup brings rows back under the same ids).
        out["deleted"] = JsonPrimitive(false)
        return JsonObject(out)
    }

    /**
     * The row's server id, chosen the first time it is pushed. Rows two devices may create on their own
     * (default categories, the same day of a trip, the same traveller on a trip) get an id derived from
     * what they are, so both devices land on the same server row instead of making duplicates.
     */
    private suspend fun <E : Any> assignRemoteId(t: SyncTable<E>, e: E, row: SyncRow, remote: Map<String, JsonElement>, uid: String): String? {
        fun s(name: String) = remote[name]?.jsonPrimitive?.contentOrNull
        val candidate = when (t.name) {
            "trips" -> (e as TripEntity).uuid.takeIf(::isUuid) ?: return null
            "travellers" -> derived(uid, "traveller", s("name")?.trim()?.lowercase())
            "expense_categories" -> derived(uid, "category", s("name")?.trim()?.lowercase())
            "holidays" -> derived(uid, "holiday", s("owner"), s("date"))
            "trip_travellers" -> derived("trip_traveller", s("trip_id"), s("traveller_id"))
            "currency_rates" -> derived("rate", s("trip_id"), s("currency"))
            "itinerary_days" -> derived("day", s("trip_id"), s("date"))
            "diary_entry_tags" -> derived("entry_tag", s("entry_id"), s("tag_name")?.lowercase())
            else -> UUID.randomUUID().toString()
        }
        val taken = dao.rowByRemote(t.name, candidate)?.let { it.localKey != row.localKey } ?: false
        val id = if (taken) UUID.randomUUID().toString() else candidate
        dao.setRemoteId(t.name, row.localKey, id)
        if (t.name == "trips") dao.upsertRow(dao.row(t.name, row.localKey)!!.copy(remoteId = id, owner = row.owner ?: uid))
        return id
    }

    private fun derived(vararg parts: String?): String =
        UUID.nameUUIDFromBytes(("travelogue:" + parts.joinToString("|") { it.orEmpty() }).toByteArray()).toString()

    private suspend fun remoteIdOf(table: String, localKey: String): String? = dao.row(table, localKey)?.remoteId

    // ------------------------------------------------------------------------------------------
    // Files
    // ------------------------------------------------------------------------------------------

    /** Uploads a media file once. False means try the row again later. */
    private suspend fun upload(path: String, documentMime: String?): Boolean {
        if (dao.isUploaded(path)) return true
        val key = storageKey(path) ?: return true
        val file = media.file(path)
        // Not here: either another member's file we never downloaded, or lost. Nothing to send.
        if (!file.exists()) return true
        val isImage = file.extension.lowercase() in MediaStorage.IMAGE_EXT || documentMime?.startsWith("image/") == true
        val webp = if (isImage) ImageOptimizer.toWebp(file) else null
        // Pictures go up as a small WebP; anything else is gzipped when that makes it smaller (lossless).
        val bytes = webp ?: FilePacking.pack(file.readBytes().also { if (it.size > MAX_FILE_BYTES) { Log.w(TAG, "skip large file $path"); return true } })
        val type = when {
            webp != null -> ContentType("image", "webp")
            // Packed bytes are no longer a PDF (or whatever it was) to anything but this app.
            FilePacking.isPacked(bytes) -> ContentType.Application.OctetStream
            documentMime != null -> runCatching { ContentType.parse(documentMime) }.getOrDefault(ContentType.Application.OctetStream)
            else -> ContentType.Application.OctetStream
        }
        bucket.upload(key, bytes) {
            upsert = true
            contentType = type
        }
        Log.i(TAG, "uploaded ${file.extension} ${file.length() / 1024} KB as ${bytes.size / 1024} KB")
        dao.upsertFile(SyncFile(path))
        return true
    }

    private suspend fun pushFileDeletes() {
        for (d in dao.fileDeletes()) {
            val trip = d.tripId?.let { dao.trip(it) }
            // A trip removed as a whole is handled by purgeTripFolder (owner) or leave_trip (others).
            if (trip != null && isUuid(trip.uuid)) {
                storageKey(d.path)?.let { key -> runCatching { bucket.delete(listOf(key)) } }
            }
            dao.forgetFileDelete(d.path)
            dao.forgetFile(d.path)
        }
    }

    /** Removes every file of a trip from Storage. */
    suspend fun purgeTripFolder(tripRemoteId: String) {
        val keys = mutableListOf<String>()
        for (item in bucket.list(tripRemoteId)) {
            if (item.id == null) bucket.list("$tripRemoteId/${item.name}").filter { it.id != null }.forEach { keys += "$tripRemoteId/${item.name}/${it.name}" }
            else keys += "$tripRemoteId/${item.name}"
        }
        keys.chunked(100).forEach { bucket.delete(it) }
    }

    private suspend fun downloadMissingFiles() = coroutineScope {
        val all = dao.allMediaPaths().filter { isUuid(it.tripUuid) && !media.file(it.path).exists() }
        if (all.isNotEmpty() && !allowDownloads()) {
            _downloads.value = Downloads(all.size, waitingForWifi = true)
            return@coroutineScope
        }
        _downloads.value = Downloads(all.size)
        val missing = all.take(MAX_DOWNLOADS_PER_SYNC)
        val gate = Semaphore(4)
        val left = java.util.concurrent.atomic.AtomicInteger(all.size)
        try { missing.map { row ->
            async {
                gate.withPermit {
                    val key = storageKey(row.path) ?: return@withPermit false
                    runCatching {
                        val bytes = FilePacking.unpack(bucket.downloadAuthenticated(key))
                        val target = media.file(row.path)
                        target.parentFile?.mkdirs()
                        val tmp = File(target.path + ".part")
                        tmp.writeBytes(bytes)
                        tmp.renameTo(target)
                        dao.upsertFile(SyncFile(row.path))
                    }.onFailure { Log.w(TAG, "download $key", it) }.isSuccess.also { ok ->
                        if (ok) {
                            _downloads.value = Downloads(left.decrementAndGet())
                            // Let screens show photos as they arrive, a few at a time.
                            if (left.get() % 4 == 0) MediaDownloads.arrived()
                        }
                    }
                }
            }
        }.awaitAll().let { got -> if (got.any { it }) MediaDownloads.arrived() } } finally {
            _downloads.value = Downloads(dao.allMediaPaths().count { isUuid(it.tripUuid) && !media.file(it.path).exists() })
        }
    }

    // ------------------------------------------------------------------------------------------
    // Pull
    // ------------------------------------------------------------------------------------------

    /**
     * Trips joined since the last sync arrive whole (their rows are older than our cursors), and trips
     * we were removed from, or that their owner deleted, are taken off this phone.
     */
    private suspend fun reconcileTrips(uid: String) {
        if (dao.state(cursorKey("trips")) == null) return // the first pull fetches everything anyway
        val member = supabase.from("trip_members").select(Columns.list("trip_id")) { filter { eq("user_id", uid) } }
            .decodeList<Membership>().map { it.tripId }.toSet()
        val known = dao.syncedTrips()
        val knownIds = known.mapNotNull { it.remoteId }.toSet()
        for (tripId in member - knownIds) fetchWholeTrip(tripId, uid)
        for (row in known) {
            val remote = row.remoteId ?: continue
            if (remote in member || row.dirty == 1) continue
            // Double-check: a trip we can still read is not gone.
            val visible = supabase.from("trips").select(Columns.list("id")) { filter { eq("id", remote) } }.decodeList<JsonObject>()
            if (visible.isEmpty()) {
                val reason = runCatching {
                    supabase.postgrest.rpc("trip_gone_reason", buildJsonObject { put("t", remote) }).decodeAs<String>()
                }.getOrNull()
                if (reason == "member") continue
                noticeFor(row, if (reason == "deleted") TripNotice.DELETED else TripNotice.REMOVED, uid)
                removeLocalTrip(row.localKey.toLong())
            }
        }
    }

    /** A notice for a shared trip that goes away, unless this user owned it (they did it themselves). */
    private suspend fun noticeFor(row: SyncRow, reason: String, uid: String) {
        if (row.owner == null || row.owner == uid) return
        val name = row.localKey.toLongOrNull()?.let { dao.trip(it) }?.name ?: return
        shared.addNotice(TripNotice("${row.remoteId}:$reason", name, reason, System.currentTimeMillis()))
    }

    private suspend fun fetchWholeTrip(tripRemoteId: String, uid: String) {
        for (t in SYNC_TABLES) {
            if (t.scope != Scope.TRIP) continue
            var from = 0L
            while (true) {
                val rows = supabase.from(t.name).select {
                    filter { if (t.name == "trips") eq("id", tripRemoteId) else eq("trip_id", tripRemoteId) }
                    order("modified_at", Order.ASCENDING)
                    range(from, from + PAGE - 1)
                }.decodeList<JsonObject>()
                apply(t, rows, uid)
                if (rows.size < PAGE) break
                from += PAGE
            }
        }
    }

    private suspend fun pull(t: SyncTable<*>, uid: String) {
        val cursorKey = cursorKey(t.name)
        val start = dao.state(cursorKey)?.let(::rewind)
        collecting = start != null && t.name in ACTIVITY_TABLES
        try { pullPages(t, uid, cursorKey, start) } finally { collecting = false }
    }

    private suspend fun pullPages(t: SyncTable<*>, uid: String, cursorKey: String, first: String?) {
        var start = first
        while (true) {
            val since = start
            val rows = supabase.from(t.name).select {
                if (since != null) filter { gte("modified_at", since) }
                order("modified_at", Order.ASCENDING)
                limit(PAGE.toLong())
            }.decodeList<JsonObject>()
            if (rows.isEmpty()) {
                if (dao.state(cursorKey) == null) dao.setState(SyncState(cursorKey, EPOCH))
                break
            }
            apply(t, rows, uid)
            val newest = rows.last()["modified_at"]!!.jsonPrimitive.content
            val saved = dao.state(cursorKey)
            if (saved == null || saved == EPOCH || OffsetDateTime.parse(newest) > OffsetDateTime.parse(saved)) {
                dao.setState(SyncState(cursorKey, newest))
            }
            if (rows.size < PAGE || newest == since) break
            start = newest
        }
    }

    /** Applies server rows, fetching any parents we have not seen first. */
    private suspend fun apply(t: SyncTable<*>, rows: List<JsonObject>, uid: String, depth: Int = 0) {
        if (rows.isEmpty()) return
        if (depth < 3) fetchMissingParents(t, rows, uid, depth)
        quietly {
            for (r in rows) runCatching { applyRow(t, r, uid) }.onFailure { Log.w(TAG, "apply ${t.name} ${r["id"]}", it) }
        }
    }

    /** Runs [block] in one transaction with the change triggers quiet, so server changes are not echoed back. */
    private suspend fun <T> quietly(block: suspend () -> T): T = db.withTransaction {
        val already = dao.state(KEY_APPLYING) == "1"
        if (!already) dao.setState(SyncState(KEY_APPLYING, "1"))
        try {
            block()
        } finally {
            if (!already) dao.setState(SyncState(KEY_APPLYING, "0"))
        }
    }

    private suspend fun fetchMissingParents(t: SyncTable<*>, rows: List<JsonObject>, uid: String, depth: Int) {
        val wanted = mutableMapOf<String, MutableSet<String>>()
        for (r in rows) {
            if (r["deleted"]?.jsonPrimitive?.booleanOrNull == true) continue
            for (ref in t.refs) {
                val id = r[snake(ref.field)]?.jsonPrimitive?.contentOrNull ?: continue
                if (localKeyOf(ref.parent, id) == null) wanted.getOrPut(ref.parent) { mutableSetOf() } += id
            }
            polymorphicParent(t.name, r["owner_type"]?.jsonPrimitive?.contentOrNull)?.let { parent ->
                val id = r["owner_id"]?.jsonPrimitive?.contentOrNull ?: return@let
                if (localKeyOf(parent, id) == null) wanted.getOrPut(parent) { mutableSetOf() } += id
            }
        }
        for ((parent, ids) in wanted) {
            val pt = SYNC_TABLES_BY_NAME[parent] ?: continue
            for (chunk in ids.chunked(100)) {
                val found = supabase.from(parent).select { filter { isIn("id", chunk) } }.decodeList<JsonObject>()
                apply(pt, found, uid, depth + 1)
            }
        }
    }

    private suspend fun localKeyOf(table: String, remoteId: String): String? =
        dao.rowByRemote(table, remoteId)?.localKey ?: dao.alias(table, remoteId)

    private suspend fun <E : Any> applyRow(t: SyncTable<E>, r: JsonObject, uid: String) {
        val remoteId = r["id"]!!.jsonPrimitive.content
        val modifiedAt = r["modified_at"]?.jsonPrimitive?.contentOrNull
        val deleted = r["deleted"]?.jsonPrimitive?.booleanOrNull == true
        var key = localKeyOf(t.name, remoteId)
        var existing = key?.let { dao.row(t.name, it) }
        if (existing != null && existing.remoteId == remoteId && existing.remoteModifiedAt == modifiedAt && !deleted) return

        if (deleted) {
            // An edit here that has not gone up yet wins over the deletion (last write wins).
            if (key != null && existing?.dirty != 1) {
                if (t.name == "trips" && existing != null) noticeFor(existing, TripNotice.DELETED, uid)
                deleteLocal(t, key)
            }
            return
        }
        val local = fromRemote(t, r, uid) ?: return

        // A row this phone already has under another id: link them rather than make a duplicate.
        if (key == null) {
            key = findTwin(t, local, r, uid)
            existing = key?.let { dao.row(t.name, it) }
            if (key != null && existing?.remoteId != null && existing.remoteId != remoteId) {
                dao.upsertAlias(SyncAlias(t.name, remoteId, key))
            }
        }
        // Local edits not pushed yet win; they go up on the next push.
        if (existing?.dirty == 1) {
            if (existing.remoteId == null) dao.upsertRow(existing.copy(remoteId = remoteId))
            return
        }
        if (t.hasId) local["id"] = JsonPrimitive(key?.toLongOrNull() ?: 0L)
        val entity = json.decodeFromJsonElement(t.serializer, JsonObject(local))
        val saved = dao.(t.save)(entity)
        val newKey = if (t.hasId) (key?.takeIf { saved <= 0 } ?: saved.toString()) else t.key(entity)
        val tripId = when (t.name) {
            "trips" -> newKey.toLong()
            "expense_splits" -> dao.row("expenses", local["expenseId"]!!.jsonPrimitive.content)?.tripId
            "diary_entry_tags" -> dao.row("diary_entries", local["entryId"]!!.jsonPrimitive.content)?.tripId
            else -> local["tripId"]?.jsonPrimitive?.longOrNull
        }
        val keepRemote = existing?.remoteId?.takeIf { it != remoteId && key == newKey }
        dao.upsertRow(
            SyncRow(
                tbl = t.name, localKey = newKey, remoteId = keepRemote ?: remoteId, tripId = tripId,
                dirty = 0, deleted = 0, version = existing?.version ?: 0, remoteModifiedAt = modifiedAt,
                owner = r["owner_id"]?.jsonPrimitive?.contentOrNull.takeIf { t.name == "trips" },
                createdBy = r["created_by"]?.jsonPrimitive?.contentOrNull ?: existing?.createdBy,
                updatedBy = r["updated_by"]?.jsonPrimitive?.contentOrNull ?: existing?.updatedBy,
            ),
        )
        val author = r["created_by"]?.jsonPrimitive?.contentOrNull
        if (collecting && existing == null && tripId != null && author != null && author != uid) {
            record(tripId, author, t.name)
        }
    }

    /** The server row in local form (camelCase, local ids), or null if a parent it needs is missing. */
    private suspend fun fromRemote(t: SyncTable<*>, r: JsonObject, uid: String): MutableMap<String, JsonElement>? {
        val out = linkedMapOf<String, JsonElement>()
        for ((k, v) in r) {
            if (k in SERVER_ONLY || k == "id") continue
            val field = camel(k)
            val ref = t.refs.firstOrNull { it.field == field }
            if (ref != null) {
                val lid = v.jsonPrimitive.contentOrNull?.let { localKeyOf(ref.parent, it) }?.toLongOrNull()
                if (lid == null && ref.required) return null
                out[field] = lid?.let(::JsonPrimitive) ?: JsonNull
                continue
            }
            out[field] = v
        }
        when (t.name) {
            "trips" -> {
                out["uuid"] = JsonPrimitive(r["id"]!!.jsonPrimitive.content)
                out.remove("ownerId")
            }
            "expenses" -> {
                val name = out.remove("categoryName")?.jsonPrimitive?.contentOrNull
                val icon = out.remove("categoryIcon")?.jsonPrimitive?.contentOrNull
                val color = out.remove("categoryColor")?.jsonPrimitive?.longOrNull
                out["categoryId"] = name?.let { localCategory(it, icon, color) }?.let(::JsonPrimitive) ?: JsonNull
            }
            "expense_splits" -> out.remove("tripId")
            "diary_entry_tags" -> {
                out.remove("tripId")
                val name = out.remove("tagName")?.jsonPrimitive?.contentOrNull ?: return null
                out["tagId"] = JsonPrimitive(dao.tagNamed(name)?.id ?: dao.insertTag(name))
            }
            "trip_photos", "documents" -> {
                val parent = polymorphicParent(t.name, r["owner_type"]?.jsonPrimitive?.contentOrNull)
                val rid = r["owner_id"]?.jsonPrimitive?.contentOrNull
                out["ownerId"] = if (parent != null && rid != null) {
                    JsonPrimitive(localKeyOf(parent, rid)?.toLongOrNull() ?: return null)
                } else JsonNull
            }
        }
        return out
    }

    /** A category named on someone's expense, matched by name or added to this phone's list. */
    private suspend fun localCategory(name: String, icon: String?, color: Long?): Long =
        dao.categoryNamed(name)?.id ?: dao.upsertCategory(
            com.travelogue.app.data.db.entity.ExpenseCategoryEntity(
                name = name, iconKey = icon ?: "other", color = color ?: 0xFFA3A3A3, sortOrder = dao.maxCategorySort() + 1,
            ),
        )

    /** An existing local row that is the same thing as the incoming server row. */
    private suspend fun findTwin(t: SyncTable<*>, local: Map<String, JsonElement>, r: JsonObject, uid: String): String? {
        fun s(name: String) = local[name]?.jsonPrimitive?.contentOrNull
        return when (t.name) {
            "trips" -> dao.tripByUuid(r["id"]!!.jsonPrimitive.content)?.id?.toString()
            "expense_categories" -> s("name")?.let { dao.categoryNamed(it) }?.id?.toString()
            "itinerary_days" -> {
                val trip = local["tripId"]?.jsonPrimitive?.longOrNull ?: return null
                val date = s("date")?.let { java.time.LocalDate.parse(it) } ?: return null
                dao.dayOn(trip, date.toEpochDay())?.id?.toString()
            }
            "travellers" -> {
                if (r["user_id"]?.jsonPrimitive?.contentOrNull != uid) return null
                val name = s("name") ?: return null
                dao.travellersNamed(name).firstOrNull { dao.row("travellers", it.id.toString())?.remoteId == null }?.id?.toString()
            }
            else -> null
        }
    }

    private suspend fun deleteLocal(t: SyncTable<*>, key: String) {
        if (t.name == "trips") { removeLocalTrip(key.toLong()); return }
        if (t.files.isNotEmpty()) {
            dao.(t.load)(listOf(key)).firstOrNull()?.let { e ->
                val obj = json.encodeToJsonElement(t.serializer as kotlinx.serialization.KSerializer<Any>, e).jsonObject
                t.files.forEach { f -> obj[f]?.jsonPrimitive?.contentOrNull?.let { media.delete(it) } }
            }
        }
        val (sql, args) = t.delete(key)
        db.openHelper.writableDatabase.execSQL(sql, args)
        dao.forget(t.name, key)
        dao.forgetAliases(t.name, key)
    }

    private suspend fun removeLocalTrip(tripId: Long) {
        val trip = dao.trip(tripId) ?: run { dao.forget("trips", tripId.toString()); return }
        quietly {
            db.openHelper.writableDatabase.execSQL("DELETE FROM trips WHERE id = ?", arrayOf<Any>(tripId))
            dao.forgetTrip(tripId)
        }
        media.deleteTripMedia(trip.uuid)
    }

    companion object {
        private const val TAG = "TravelogueSync"
        private const val PAGE = 500
        private const val MAX_DOWNLOADS_PER_SYNC = 200
        private const val MAX_FILE_BYTES = 25L * 1024 * 1024
        private const val EPOCH = "1970-01-01T00:00:00Z"
        const val KEY_UID = "uid"
        const val KEY_APPLYING = "applying"
        /** Tables whose new rows are worth telling people about. */
        private val ACTIVITY_TABLES = setOf("trip_photos", "places", "diary_entries", "expenses", "hotels", "bookings", "itinerary_activities", "documents")
        private val SERVER_ONLY = setOf("created_by", "updated_by", "modified_at", "deleted", "user_id")
        private val UUID_RE = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

        fun isUuid(s: String) = UUID_RE.matches(s)
        fun cursorKey(table: String) = "cursor:$table"

        /** "media/<trip uuid>/gallery/x.jpg" -> "<trip uuid>/gallery/x.jpg"; null for anything else. */
        fun storageKey(path: String): String? {
            val rest = path.removePrefix(MediaStorage.MEDIA_DIR + "/").takeIf { it != path } ?: return null
            return rest.takeIf { isUuid(it.substringBefore('/')) && !it.contains("..") }
        }

        /** Rows committed a moment late can carry an earlier time, so each pull looks back 30 seconds. */
        private fun rewind(cursor: String): String =
            OffsetDateTime.parse(cursor).minusSeconds(30).withOffsetSameInstant(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

        fun snake(s: String) = s.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()
        fun camel(s: String) = s.split('_').mapIndexed { i, p -> if (i == 0) p else p.replaceFirstChar { it.uppercase() } }.joinToString("")
    }
}
