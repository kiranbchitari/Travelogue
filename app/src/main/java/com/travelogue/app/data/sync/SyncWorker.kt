package com.travelogue.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.travelogue.app.TravelogueApp
import java.util.concurrent.TimeUnit

/**
 * Syncs now and then while the app is closed, so shared trips stay current and people hear about
 * what others added. Does nothing when nobody is signed in.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as TravelogueApp).container
        if (container.accounts.currentUserId == null) return Result.success()
        return if (container.sync.syncNow().isSuccess) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "travelogue-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
