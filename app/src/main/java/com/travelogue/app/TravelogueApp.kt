package com.travelogue.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.travelogue.app.data.sync.SyncWorker
import com.travelogue.app.di.AppContainer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class TravelogueApp : Application() {
    lateinit var container: AppContainer
        private set

    /** Activities started and not yet stopped: above zero means the app is on screen. */
    private var started = 0
    val inForeground get() = started > 0

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++ }
            override fun onActivityStopped(activity: Activity) { started-- }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        // Syncs with Supabase whenever someone is signed in; does nothing otherwise.
        container.sync.start()
        SyncWorker.schedule(this)
        // Tell people (while the app is closed) what others added to shared trips, and about trips taken away.
        container.sync.onActivity = { items ->
            if (!inForeground && container.settings.current().notifyTripChanges) container.notifier.notifyActivity(items)
        }
        // A new invitation by email: Home shows it, and a notification says so while the app is closed.
        container.sync.onSynced = {
            val fresh = container.sharing.checkNewInvites()
            if (!inForeground && container.settings.current().notifyTripChanges) fresh.forEach(container.notifier::notifyInvite)
        }
        container.appScope.launch {
            var seen: Set<String>? = null
            container.sharedTrips.notices.collect { list ->
                val before = seen
                seen = list.map { it.id }.toSet()
                if (before != null && !inForeground && container.settings.current().notifyTripChanges) {
                    list.filter { it.id !in before }.forEach(container.notifier::notifyNotice)
                }
            }
        }
        // The signed-in user's own profile (name, phone, photo), loaded once per sign-in.
        container.appScope.launch {
            container.accounts.account.map { it?.id }.distinctUntilChanged().collect { id ->
                if (id != null) runCatching { container.profiles.refresh() }
            }
        }
        container.appScope.launch {
            container.expenses.ensureDefaultCategories()
            // An import cut off by the app being killed may have left a trip's files in staging.
            runCatching { container.backup.recoverInterruptedImports() }
            // Leftover camera captures are copied into trip storage when saved; clear the temp folder.
            cacheDir.resolve("camera").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
        }
    }
}
