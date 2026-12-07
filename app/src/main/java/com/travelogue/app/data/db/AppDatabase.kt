package com.travelogue.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.travelogue.app.data.db.dao.*
import com.travelogue.app.data.db.entity.*
import com.travelogue.app.data.sync.SyncAlias
import com.travelogue.app.data.sync.SyncDao
import com.travelogue.app.data.sync.SyncFile
import com.travelogue.app.data.sync.SyncFileDelete
import com.travelogue.app.data.sync.SyncRow
import com.travelogue.app.data.sync.SyncState
import com.travelogue.app.data.sync.SyncTriggers

@Database(
    entities = [
        TripEntity::class, TravellerEntity::class, TripTravellerEntity::class, CurrencyRateEntity::class, DocumentEntity::class,
        ExpenseCategoryEntity::class, ExpenseEntity::class, ExpenseSplitEntity::class, SettlementEntity::class,
        HotelEntity::class, ItineraryDayEntity::class, ItineraryActivityEntity::class, PlaceEntity::class,
        BookingEntity::class, TravelContactEntity::class,
        DiaryEntryEntity::class, TagEntity::class, DiaryEntryTagEntity::class, TripPhotoEntity::class,
        HolidayEntity::class,
        SyncRow::class, SyncAlias::class, SyncFile::class, SyncFileDelete::class, SyncState::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun travellerDao(): TravellerDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun hotelDao(): HotelDao
    abstract fun itineraryDao(): ItineraryDao
    abstract fun placeDao(): PlaceDao
    abstract fun bookingDao(): BookingDao
    abstract fun contactDao(): ContactDao
    abstract fun diaryDao(): DiaryDao
    abstract fun photoDao(): PhotoDao
    abstract fun holidayDao(): HolidayDao
    abstract fun backupStatsDao(): BackupStatsDao
    abstract fun syncDao(): SyncDao

    companion object {
        const val NAME = "travelogue.db"

        /** Adds the holiday planner's days off. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `holidays` (`owner` TEXT NOT NULL, `date` INTEGER NOT NULL, " +
                        "`label` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`owner`, `date`))",
                )
            }
        }

        /** Adds the cover framing: which part of a trip's cover shows, and how far zoomed in. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `trips` ADD COLUMN `coverFocusX` REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE `trips` ADD COLUMN `coverFocusY` REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE `trips` ADD COLUMN `coverZoom` REAL NOT NULL DEFAULT 1.0")
            }
        }

        /**
         * Adds the Supabase sync bookkeeping and the triggers that fill it. Every existing row is marked
         * as changed, so signing in for the first time uploads what is already on the phone.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                createSyncTables(db)
                SyncTriggers.create(db)
                SyncTriggers.backfill(db)
            }
        }

        /** Remembers who added and who last changed each synced row, for "Added by" and "Edited by". */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sync_rows` ADD COLUMN `createdBy` TEXT")
                db.execSQL("ALTER TABLE `sync_rows` ADD COLUMN `updatedBy` TEXT")
            }
        }

        /**
         * Rebuilds the sync triggers. The first ones failed every `@Update` of a tracked row and lost
         * a row's server id on `INSERT OR REPLACE` (see [SyncTriggers]). No table changes.
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) = SyncTriggers.create(db)
        }

        private fun createSyncTables(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_rows` (`tbl` TEXT NOT NULL, `localKey` TEXT NOT NULL, `remoteId` TEXT, " +
                    "`tripId` INTEGER, `dirty` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, `version` INTEGER NOT NULL, " +
                    "`remoteModifiedAt` TEXT, `owner` TEXT, PRIMARY KEY(`tbl`, `localKey`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_rows_tbl_remoteId` ON `sync_rows` (`tbl`, `remoteId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_rows_dirty` ON `sync_rows` (`dirty`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_alias` (`tbl` TEXT NOT NULL, `remoteId` TEXT NOT NULL, `localKey` TEXT NOT NULL, " +
                    "PRIMARY KEY(`tbl`, `remoteId`))",
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS `sync_files` (`path` TEXT NOT NULL, `uploaded` INTEGER NOT NULL, PRIMARY KEY(`path`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `sync_file_deletes` (`path` TEXT NOT NULL, `tripId` INTEGER, PRIMARY KEY(`path`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `sync_state` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
        }

        /**
         * Explicit migrations only. Never use fallbackToDestructiveMigration: losing years of travel
         * memories on an app update is not acceptable. Add each new Migration(n, n+1) here and bump
         * the database version; the exported schemas in app/schemas let them be tested.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                // A fresh install gets its sync tables from Room; the triggers are added here.
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) = SyncTriggers.create(db)
                })
                .build()
    }
}
