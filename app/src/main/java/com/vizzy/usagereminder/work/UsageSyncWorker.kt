package com.vizzy.usagereminder.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.data.RefreshInterval
import com.vizzy.usagereminder.repository.SyncOutcome
import java.util.concurrent.TimeUnit

class SyncScheduler(context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)
    private val networkConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun ensurePeriodicSync(interval: RefreshInterval = RefreshInterval.MINUTES_15) {
        val request = PeriodicWorkRequestBuilder<UsageSyncWorker>(interval.minutes, TimeUnit.MINUTES)
            .setConstraints(networkConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun enqueueImmediateSync() {
        val request = OneTimeWorkRequestBuilder<UsageSyncWorker>()
            .setConstraints(networkConstraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(IMMEDIATE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun cancelAll() {
        workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
    }

    private companion object {
        const val PERIODIC_WORK_NAME = "usage_sync_periodic"
        const val IMMEDIATE_WORK_NAME = "usage_sync_immediate"
    }
}

class UsageSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        AppGraph.ensureInit(applicationContext)
        return when (val outcome = AppGraph.usageRepository.sync()) {
            is SyncOutcome.Success, is SyncOutcome.SignedOut -> Result.success()
            is SyncOutcome.Failure -> if (outcome.transient && runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
