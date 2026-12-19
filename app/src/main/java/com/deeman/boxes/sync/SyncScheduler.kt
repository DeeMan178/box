package com.deeman.boxes.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * WorkManager wiring. Every local change schedules a debounced one-shot sync; a periodic job
 * keeps multiple devices reasonably fresh even when the app is not opened.
 */
class SyncScheduler(private val context: Context) {

    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    fun requestSync(delaySeconds: Long = 3) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraints())
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(SyncWorker.TAG)
            .build()
        workManager.enqueueUniqueWork(SyncWorker.UNIQUE_SYNC, ExistingWorkPolicy.REPLACE, request)
    }

    fun ensurePeriodicSync(hours: Long = 6) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(hours, TimeUnit.HOURS)
            .setConstraints(networkConstraints())
            .addTag(SyncWorker.TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(SyncWorker.UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancelAll() {
        workManager.cancelUniqueWork(SyncWorker.UNIQUE_SYNC)
        workManager.cancelUniqueWork(SyncWorker.UNIQUE_PERIODIC)
    }

    private fun networkConstraints(): Constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
}
