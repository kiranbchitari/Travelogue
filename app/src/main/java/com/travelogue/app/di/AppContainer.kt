package com.travelogue.app.di

import android.content.Context
import com.travelogue.app.core.storage.MediaStorage
import com.travelogue.app.data.backup.BackupManager
import com.travelogue.app.data.backup.DemoDataSeeder
import com.travelogue.app.data.db.AppDatabase
import com.travelogue.app.BuildConfig
import com.travelogue.app.data.location.PlaceLocator
import com.travelogue.app.data.location.HereFinder
import com.travelogue.app.data.location.RoadRoutes
import com.travelogue.app.data.tripmode.TripMode
import com.travelogue.app.data.repository.*
import com.travelogue.app.data.settings.SettingsRepository
import com.travelogue.app.data.sync.AccountRepository
import com.travelogue.app.data.sync.CollaborationRepository
import com.travelogue.app.data.sync.NetworkMonitor
import com.travelogue.app.data.sync.ProfileRepository
import com.travelogue.app.data.sync.SharedTrips
import com.travelogue.app.data.sync.SupabaseBackend
import com.travelogue.app.data.sync.SyncEngine
import com.travelogue.app.data.sync.SyncManager
import com.travelogue.app.data.sync.TripNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Hand-wired dependency graph (no DI framework). One instance lives in [com.travelogue.app.TravelogueApp].
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Scope for work that must outlive a screen (imports, exports). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val media: MediaStorage by lazy { MediaStorage(appContext) }
    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    val trips: TripRepository by lazy { TripRepository(database, media) }
    val expenses: ExpenseRepository by lazy { ExpenseRepository(database, media) }
    val photos: PhotoRepository by lazy { PhotoRepository(database, media) }
    val journal: JournalRepository by lazy { JournalRepository(database, media, photos, trips) }
    val diary: DiaryRepository by lazy { DiaryRepository(database, photos) }
    val holidays: HolidayRepository by lazy { HolidayRepository(database) }

    val backup: BackupManager by lazy { BackupManager(appContext, database, media, expenses, settings) }
    // Supabase backend: account, sync and sharing.
    val supabase by lazy { SupabaseBackend.create() }
    val accounts: AccountRepository by lazy { AccountRepository(supabase, appScope) }
    val profiles: ProfileRepository by lazy { ProfileRepository(supabase, database.syncDao(), accounts, appContext, appScope) }
    val network: NetworkMonitor by lazy { NetworkMonitor(appContext, appScope) }
    val sharedTrips: SharedTrips by lazy { SharedTrips(database.syncDao(), appScope) }
    val syncEngine: SyncEngine by lazy {
        SyncEngine(supabase, database, media, sharedTrips) { !settings.current().wifiOnlyPhotos || network.isUnmetered() }
    }
    val sync: SyncManager by lazy { SyncManager(supabase, syncEngine, accounts, database.syncDao(), network, appScope) }
    val sharing: CollaborationRepository by lazy { CollaborationRepository(supabase, database, media, sync, syncEngine, accounts, sharedTrips) }
    val notifier: TripNotifier by lazy { TripNotifier(appContext) }
    /** Finds where places are (from their map link or name) so they can go on a trip's route map. */
    val locator: PlaceLocator by lazy {
        PlaceLocator(appContext, database, appScope, isOnline = { network.isOnline() }, canEdit = { sharing.canEdit(it).first() })
    }
    /** Whether the app is narrowed to one trip, and which. */
    val tripMode: TripMode by lazy { TripMode(settings, trips, appScope) }
    /** Where the phone is right now, for checking in to a place. */
    val here: HereFinder by lazy { HereFinder(appContext) }
    /** Looks up the roads between a route's stops, and keeps them on the phone. */
    val roads: RoadRoutes by lazy {
        RoadRoutes(
            File(appContext.filesDir, "road-routes"), appScope, isOnline = { network.isOnline() },
            baseUrl = BuildConfig.ROUTING_URL, userAgent = "Travelogue/${BuildConfig.VERSION_NAME} (Android)",
        )
    }

    val demo: DemoDataSeeder by lazy { DemoDataSeeder(appContext, database, media, trips, expenses, journal, diary, photos, settings) }
}
