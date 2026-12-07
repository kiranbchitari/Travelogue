package com.travelogue.app.data.sync

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import com.travelogue.app.data.db.entity.*
import kotlinx.coroutines.flow.Flow

/**
 * The sync bookkeeping for one row of a synced table, written by SQLite triggers (see [SyncTriggers])
 * so that no repository or screen has to know about syncing.
 *
 * [localKey] is the row's id as text, or its composite key ("tripId:travellerId"). [remoteId] is the
 * row's uuid in Supabase, set the first time it is pushed or when it arrives from the server.
 * [dirty] means the local row changed since it was last pushed; [deleted] means it was deleted
 * locally and the deletion still has to reach the server. [version] grows with every local change,
 * so a push only clears [dirty] if nothing changed while it was in flight.
 */
@Entity(
    tableName = "sync_rows",
    primaryKeys = ["tbl", "localKey"],
    indices = [Index(value = ["tbl", "remoteId"], unique = true), Index("dirty")],
)
data class SyncRow(
    val tbl: String,
    val localKey: String,
    val remoteId: String? = null,
    /** Local id of the trip the row belongs to (null for a user's own rows such as travellers). */
    val tripId: Long? = null,
    val dirty: Int = 0,
    val deleted: Int = 0,
    val version: Long = 0,
    /** The server's modified_at for the copy we hold, so an unchanged row is not applied twice. */
    val remoteModifiedAt: String? = null,
    /** For trips: the owner's user id on the server. */
    val owner: String? = null,
    /** Who added the row and who last changed it (server user ids), as far as this phone knows. */
    val createdBy: String? = null,
    val updatedBy: String? = null,
)

/** A row's local key and who added it. */
data class RowAuthor(val localKey: String, val createdBy: String?)

/** A second server id that resolves to an existing local row (two devices made the same day or category). */
@Entity(tableName = "sync_alias", primaryKeys = ["tbl", "remoteId"])
data class SyncAlias(val tbl: String, val remoteId: String, val localKey: String)

/** A media file known to be in Supabase Storage (uploaded from here, or downloaded). */
@Entity(tableName = "sync_files")
data class SyncFile(@PrimaryKey val path: String, val uploaded: Boolean = true)

/** A media file the user removed here, whose copy in Storage should go too. */
@Entity(tableName = "sync_file_deletes")
data class SyncFileDelete(@PrimaryKey val path: String, val tripId: Long?)

/** Small key/value state: pull cursors, the signed-in user, the "applying remote changes" flag. */
@Entity(tableName = "sync_state")
data class SyncState(@PrimaryKey val key: String, val value: String)

@Dao
interface SyncDao {
    // Bookkeeping
    @Query("SELECT * FROM sync_rows WHERE tbl = :tbl AND dirty = 1") suspend fun dirtyRows(tbl: String): List<SyncRow>
    @Query("SELECT COUNT(*) FROM sync_rows WHERE dirty = 1") fun observeDirtyCount(): Flow<Int>
    @Query("SELECT * FROM sync_rows WHERE tbl = :tbl AND localKey = :key") suspend fun row(tbl: String, key: String): SyncRow?
    @Query("SELECT * FROM sync_rows WHERE tbl = :tbl AND remoteId = :remoteId") suspend fun rowByRemote(tbl: String, remoteId: String): SyncRow?
    @Query("SELECT localKey FROM sync_alias WHERE tbl = :tbl AND remoteId = :remoteId") suspend fun alias(tbl: String, remoteId: String): String?
    @Query("SELECT * FROM sync_rows WHERE tbl = 'trips' AND remoteId IS NOT NULL") suspend fun syncedTrips(): List<SyncRow>
    @Upsert suspend fun upsertRow(row: SyncRow)
    @Upsert suspend fun upsertAlias(alias: SyncAlias)
    @Query("UPDATE sync_rows SET remoteId = :remoteId WHERE tbl = :tbl AND localKey = :key") suspend fun setRemoteId(tbl: String, key: String, remoteId: String)
    @Query(
        "UPDATE sync_rows SET dirty = 0, remoteModifiedAt = COALESCE(:modifiedAt, remoteModifiedAt), " +
            "createdBy = COALESCE(createdBy, :uid), updatedBy = COALESCE(:uid, updatedBy) " +
            "WHERE tbl = :tbl AND localKey = :key AND version = :version",
    )
    suspend fun markPushed(tbl: String, key: String, version: Long, modifiedAt: String?, uid: String? = null)
    @Query("SELECT localKey FROM sync_rows WHERE tbl = :tbl AND tripId = :tripId AND dirty = 1 AND deleted = 0")
    fun observeWaitingKeys(tbl: String, tripId: Long): Flow<List<String>>
    @Query("SELECT localKey, createdBy FROM sync_rows WHERE tbl = :tbl AND tripId = :tripId AND createdBy IS NOT NULL")
    fun observeAuthors(tbl: String, tripId: Long): Flow<List<RowAuthor>>
    @Query("SELECT * FROM sync_rows WHERE tbl = 'trips' AND remoteId IS NOT NULL") fun observeSyncedTrips(): Flow<List<SyncRow>>
    @Query("SELECT value FROM sync_state WHERE key = :key") fun observeState(key: String): Flow<String?>
    @Query("DELETE FROM sync_rows WHERE tbl = :tbl AND localKey = :key AND deleted = 1 AND version = :version") suspend fun forgetDeleted(tbl: String, key: String, version: Long)
    @Query("DELETE FROM sync_rows WHERE tbl = :tbl AND localKey = :key") suspend fun forget(tbl: String, key: String)
    @Query("DELETE FROM sync_alias WHERE tbl = :tbl AND localKey = :key") suspend fun forgetAliases(tbl: String, key: String)
    @Query("DELETE FROM sync_rows WHERE tripId = :tripId OR (tbl = 'trips' AND localKey = CAST(:tripId AS TEXT))") suspend fun forgetTrip(tripId: Long)
    @Query("SELECT * FROM sync_rows WHERE tbl = 'trips' AND localKey = CAST(:tripId AS TEXT)") fun observeTripRow(tripId: Long): Flow<SyncRow?>
    @Query("UPDATE sync_rows SET dirty = 1, deleted = 0, version = version + 1 WHERE tbl = :tbl AND localKey = :key") suspend fun markDirty(tbl: String, key: String)

    /** Signing in with a different account: everything here becomes that account's data. */
    @Query("UPDATE sync_rows SET remoteId = NULL, remoteModifiedAt = NULL, owner = NULL, createdBy = NULL, updatedBy = NULL, dirty = 1, version = version + 1") suspend fun resetAllRows()
    @Query("DELETE FROM sync_rows WHERE deleted = 1") suspend fun dropTombstones()
    @Query("DELETE FROM sync_alias") suspend fun clearAliases()
    @Query("DELETE FROM sync_files") suspend fun clearFiles()
    @Query("DELETE FROM sync_file_deletes") suspend fun clearFileDeletes()
    @Query("DELETE FROM sync_state WHERE key != 'applying'") suspend fun clearState()

    // Files
    @Query("SELECT EXISTS(SELECT 1 FROM sync_files WHERE path = :path AND uploaded = 1)") suspend fun isUploaded(path: String): Boolean
    @Upsert suspend fun upsertFile(file: SyncFile)
    @Query("SELECT * FROM sync_file_deletes") suspend fun fileDeletes(): List<SyncFileDelete>
    @Query("DELETE FROM sync_file_deletes WHERE path = :path") suspend fun forgetFileDelete(path: String)
    @Query("DELETE FROM sync_files WHERE path = :path") suspend fun forgetFile(path: String)

    /** Every media path the database points at, with the trip it belongs to. */
    @Query(
        """
        SELECT t.uuid AS tripUuid, x.path AS path FROM (
            SELECT id AS tripId, coverPath AS path FROM trips WHERE coverPath IS NOT NULL
            UNION ALL SELECT tripId, relativePath FROM trip_photos
            UNION ALL SELECT tripId, relativePath FROM documents
            UNION ALL SELECT tripId, receiptPath FROM expenses WHERE receiptPath IS NOT NULL
            UNION ALL SELECT tripId, photoPath FROM itinerary_activities WHERE photoPath IS NOT NULL
        ) x INNER JOIN trips t ON t.id = x.tripId
        """,
    )
    suspend fun allMediaPaths(): List<MediaPathRow>

    // State
    @Query("SELECT value FROM sync_state WHERE key = :key") suspend fun state(key: String): String?
    @Upsert suspend fun setState(state: SyncState)
    @Query("DELETE FROM sync_state WHERE key = :key") suspend fun clearStateKey(key: String)

    // Rows of each synced table, by local key
    @Query("SELECT * FROM trips WHERE id IN (:ids)") suspend fun trips(ids: List<Long>): List<TripEntity>
    @Query("SELECT * FROM trips WHERE uuid = :uuid") suspend fun tripByUuid(uuid: String): TripEntity?
    @Query("SELECT * FROM trips WHERE id = :id") suspend fun trip(id: Long): TripEntity?
    @Query("SELECT * FROM travellers WHERE id IN (:ids)") suspend fun travellers(ids: List<Long>): List<TravellerEntity>
    @Query("SELECT * FROM travellers WHERE name = :name COLLATE NOCASE") suspend fun travellersNamed(name: String): List<TravellerEntity>
    @Query("SELECT * FROM expense_categories WHERE id IN (:ids)") suspend fun categories(ids: List<Long>): List<ExpenseCategoryEntity>
    @Query("SELECT * FROM expense_categories WHERE id = :id") suspend fun category(id: Long): ExpenseCategoryEntity?
    @Query("SELECT * FROM expense_categories WHERE name = :name COLLATE NOCASE LIMIT 1") suspend fun categoryNamed(name: String): ExpenseCategoryEntity?
    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM expense_categories") suspend fun maxCategorySort(): Int
    @Query("SELECT * FROM holidays") suspend fun holidays(): List<HolidayEntity>
    @Query("SELECT * FROM trip_travellers") suspend fun tripTravellers(): List<TripTravellerEntity>
    @Query("SELECT * FROM currency_rates") suspend fun currencyRates(): List<CurrencyRateEntity>
    @Query("SELECT * FROM itinerary_days WHERE id IN (:ids)") suspend fun days(ids: List<Long>): List<ItineraryDayEntity>
    @Query("SELECT * FROM itinerary_days WHERE tripId = :tripId AND date = :epochDay") suspend fun dayOn(tripId: Long, epochDay: Long): ItineraryDayEntity?
    @Query("SELECT * FROM itinerary_activities WHERE id IN (:ids)") suspend fun activities(ids: List<Long>): List<ItineraryActivityEntity>
    @Query("SELECT * FROM hotels WHERE id IN (:ids)") suspend fun hotels(ids: List<Long>): List<HotelEntity>
    @Query("SELECT * FROM places WHERE id IN (:ids)") suspend fun places(ids: List<Long>): List<PlaceEntity>
    @Query("SELECT * FROM bookings WHERE id IN (:ids)") suspend fun bookings(ids: List<Long>): List<BookingEntity>
    @Query("SELECT * FROM contacts WHERE id IN (:ids)") suspend fun contacts(ids: List<Long>): List<TravelContactEntity>
    @Query("SELECT * FROM expenses WHERE id IN (:ids)") suspend fun expenses(ids: List<Long>): List<ExpenseEntity>
    @Query("SELECT * FROM expense_splits WHERE id IN (:ids)") suspend fun splits(ids: List<Long>): List<ExpenseSplitEntity>
    @Query("SELECT * FROM settlements WHERE id IN (:ids)") suspend fun settlements(ids: List<Long>): List<SettlementEntity>
    @Query("SELECT * FROM diary_entries WHERE id IN (:ids)") suspend fun diaryEntries(ids: List<Long>): List<DiaryEntryEntity>
    @Query("SELECT * FROM diary_entry_tags") suspend fun entryTags(): List<DiaryEntryTagEntity>
    @Query("SELECT * FROM tags WHERE id = :id") suspend fun tag(id: Long): TagEntity?
    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1") suspend fun tagNamed(name: String): TagEntity?
    @Query("SELECT * FROM trip_photos WHERE id IN (:ids)") suspend fun photos(ids: List<Long>): List<TripPhotoEntity>
    @Query("SELECT * FROM documents WHERE id IN (:ids)") suspend fun documents(ids: List<Long>): List<DocumentEntity>

    // Writes that arrive from the server. Upsert never deletes, so a trip's children are never cascaded away.
    @Upsert suspend fun upsertTrip(e: TripEntity): Long
    @Upsert suspend fun upsertTraveller(e: TravellerEntity): Long
    @Upsert suspend fun upsertCategory(e: ExpenseCategoryEntity): Long
    @Upsert suspend fun upsertHoliday(e: HolidayEntity): Long
    @Upsert suspend fun upsertTripTraveller(e: TripTravellerEntity): Long
    @Upsert suspend fun upsertRate(e: CurrencyRateEntity): Long
    @Upsert suspend fun upsertDay(e: ItineraryDayEntity): Long
    @Upsert suspend fun upsertActivity(e: ItineraryActivityEntity): Long
    @Upsert suspend fun upsertHotel(e: HotelEntity): Long
    @Upsert suspend fun upsertPlace(e: PlaceEntity): Long
    @Upsert suspend fun upsertBooking(e: BookingEntity): Long
    @Upsert suspend fun upsertContact(e: TravelContactEntity): Long
    @Upsert suspend fun upsertExpense(e: ExpenseEntity): Long
    @Upsert suspend fun upsertSplit(e: ExpenseSplitEntity): Long
    @Upsert suspend fun upsertSettlement(e: SettlementEntity): Long
    @Upsert suspend fun upsertDiaryEntry(e: DiaryEntryEntity): Long
    @Upsert suspend fun upsertEntryTag(e: DiaryEntryTagEntity): Long
    @Upsert suspend fun upsertPhoto(e: TripPhotoEntity): Long
    @Upsert suspend fun upsertDocument(e: DocumentEntity): Long
    @Query("INSERT INTO tags (name) VALUES (:name)") suspend fun insertTag(name: String): Long
}

data class MediaPathRow(val tripUuid: String, val path: String)

/**
 * SQLite triggers that record every local change in [SyncRow]. They stay quiet while the sync engine
 * applies changes from the server (sync_state 'applying' = '1'), so remote edits are not echoed back.
 *
 * None of them may use `INSERT OR IGNORE`: inside a trigger SQLite replaces that with the conflict
 * policy of the statement that fired it. Room's `@Update` is `UPDATE OR ABORT`, which turned the
 * "ignore" into a UNIQUE failure on every edit of a row already tracked, and `INSERT OR REPLACE`
 * turned it into a replace that wiped the row's server id. `WHERE NOT EXISTS` has no conflict to
 * resolve, so it behaves the same under any of them.
 */
object SyncTriggers {

    /** Synced table -> (SQL for its local key given a row alias, SQL for its trip id). */
    private val keys: Map<String, Pair<(String) -> String, (String) -> String>> = mapOf(
        "trips" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.id" }),
        "travellers" to Pair({ r -> "CAST($r.id AS TEXT)" }, { _ -> "NULL" }),
        "expense_categories" to Pair({ r -> "CAST($r.id AS TEXT)" }, { _ -> "NULL" }),
        "holidays" to Pair({ r -> "$r.owner || ':' || $r.date" }, { _ -> "NULL" }),
        "trip_travellers" to Pair({ r -> "$r.tripId || ':' || $r.travellerId" }, { r -> "$r.tripId" }),
        "currency_rates" to Pair({ r -> "$r.tripId || ':' || $r.currency" }, { r -> "$r.tripId" }),
        "itinerary_days" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "itinerary_activities" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "hotels" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "places" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "bookings" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "contacts" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "expenses" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "expense_splits" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "(SELECT tripId FROM expenses WHERE id = $r.expenseId)" }),
        "settlements" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "diary_entries" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "diary_entry_tags" to Pair({ r -> "$r.entryId || ':' || $r.tagId" }, { r -> "(SELECT tripId FROM diary_entries WHERE id = $r.entryId)" }),
        "trip_photos" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
        "documents" to Pair({ r -> "CAST($r.id AS TEXT)" }, { r -> "$r.tripId" }),
    )

    /** Media columns whose files live in Storage: table -> (column, trip id SQL for OLD). */
    private val fileColumns = listOf(
        Triple("trips", "coverPath", "OLD.id"),
        Triple("trip_photos", "relativePath", "OLD.tripId"),
        Triple("documents", "relativePath", "OLD.tripId"),
        Triple("expenses", "receiptPath", "OLD.tripId"),
        Triple("itinerary_activities", "photoPath", "OLD.tripId"),
    )

    private const val QUIET = "NOT EXISTS (SELECT 1 FROM sync_state WHERE key = 'applying' AND value = '1')"

    fun create(db: SupportSQLiteDatabase) {
        keys.forEach { (table, kt) ->
            val (key, trip) = kt
            db.execSQL("DROP TRIGGER IF EXISTS sync_${table}_ins")
            db.execSQL("DROP TRIGGER IF EXISTS sync_${table}_upd")
            db.execSQL("DROP TRIGGER IF EXISTS sync_${table}_del")
            val touch = { r: String ->
                "INSERT INTO sync_rows (tbl, localKey, tripId, dirty, deleted, version) SELECT '$table', ${key(r)}, ${trip(r)}, 1, 0, 0 " +
                    "WHERE NOT EXISTS (SELECT 1 FROM sync_rows WHERE tbl = '$table' AND localKey = ${key(r)}); " +
                    "UPDATE sync_rows SET dirty = 1, deleted = 0, version = version + 1, tripId = COALESCE(${trip(r)}, tripId) " +
                    "WHERE tbl = '$table' AND localKey = ${key(r)};"
            }
            db.execSQL("CREATE TRIGGER sync_${table}_ins AFTER INSERT ON `$table` WHEN $QUIET BEGIN ${touch("NEW")} END")
            // A composite key can change in an update (rare); the old key then counts as deleted.
            db.execSQL(
                "CREATE TRIGGER sync_${table}_upd AFTER UPDATE ON `$table` WHEN $QUIET BEGIN " +
                    "UPDATE sync_rows SET dirty = 1, deleted = 1, version = version + 1 WHERE tbl = '$table' AND localKey = ${key("OLD")} AND ${key("OLD")} != ${key("NEW")}; " +
                    "${touch("NEW")} END",
            )
            db.execSQL(
                "CREATE TRIGGER sync_${table}_del AFTER DELETE ON `$table` WHEN $QUIET BEGIN " +
                    "UPDATE sync_rows SET dirty = 1, deleted = 1, version = version + 1 WHERE tbl = '$table' AND localKey = ${key("OLD")}; END",
            )
        }
        fileColumns.forEach { (table, column, trip) ->
            val forget = "INSERT INTO sync_file_deletes (path, tripId) SELECT OLD.$column, $trip " +
                "WHERE NOT EXISTS (SELECT 1 FROM sync_file_deletes WHERE path = OLD.$column);"
            db.execSQL("DROP TRIGGER IF EXISTS syncfile_${table}_${column}_upd")
            db.execSQL("DROP TRIGGER IF EXISTS syncfile_${table}_${column}_del")
            db.execSQL(
                "CREATE TRIGGER syncfile_${table}_${column}_upd AFTER UPDATE OF $column ON `$table` " +
                    "WHEN $QUIET AND OLD.$column IS NOT NULL AND (NEW.$column IS NULL OR NEW.$column != OLD.$column) BEGIN " +
                    "$forget END",
            )
            db.execSQL(
                "CREATE TRIGGER syncfile_${table}_${column}_del AFTER DELETE ON `$table` " +
                    "WHEN $QUIET AND OLD.$column IS NOT NULL BEGIN " +
                    "$forget END",
            )
        }
    }

    /** Marks every existing row as changed, so the first sync uploads what the app already holds. */
    fun backfill(db: SupportSQLiteDatabase) {
        keys.forEach { (table, kt) ->
            val (key, trip) = kt
            db.execSQL(
                "INSERT OR IGNORE INTO sync_rows (tbl, localKey, tripId, dirty, deleted, version) " +
                    "SELECT '$table', ${key("x")}, ${trip("x")}, 1, 0, 0 FROM `$table` x",
            )
        }
    }
}
