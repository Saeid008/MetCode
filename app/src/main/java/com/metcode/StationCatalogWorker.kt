package com.metcode

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Reliable periodic station-catalog refresh. WorkManager runs it only when network access is available.
 * The worker persists the validated catalog; foreground screens load the cache when they are opened.
 */
class StationCatalogWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val result = StationCatalogUpdater(applicationContext).updateBlocking(publishInMemory = false)
        return if (result.status == StationCatalogUpdateStatus.FAILED) Result.retry() else Result.success()
    }
}

object StationCatalogWorkScheduler {
    private const val PERIODIC_WORK_NAME = "metcode_station_catalog_periodic"
    const val UPDATE_INTERVAL_MILLIS = 30L * 24L * 60L * 60L * 1000L
    private val UPDATE_INTERVAL_DAYS = 30L

    fun ensurePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequest.Builder(
            StationCatalogWorker::class.java,
            UPDATE_INTERVAL_DAYS,
            TimeUnit.DAYS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
