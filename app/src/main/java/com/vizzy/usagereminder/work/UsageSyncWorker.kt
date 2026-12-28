package com.vizzy.usagereminder.work

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.SettingsStore
import com.vizzy.usagereminder.repository.SyncOutcome
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

private const val ACCOUNT_TAG = "usage_account:"

class SyncScheduler(context: Context, private val settingsStore: SettingsStore) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    private fun constraints(settings: AppSettings): Constraints {
        val network = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .apply { if (settings.wifiOnly) addTransportType(NetworkCapabilities.TRANSPORT_WIFI) }
            .build()
        return Constraints.Builder()
            // Android 8 uses CONNECTED. UsageNetwork checks the default route on every API level.
            .setRequiredNetworkRequest(network, NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(settings.batteryNotLow)
            .setRequiresCharging(settings.chargingOnly)
            .build()
    }

    fun ensurePeriodicSync(update: Boolean = false) {
        val settings = settingsStore.settings.value
        val interval = settings.refreshInterval.minutes
        val request = PeriodicWorkRequestBuilder<UsageSyncWorker>(interval, TimeUnit.MINUTES)
            // The foreground sync already handles the first read when an account is connected.
            .setInitialDelay(interval, TimeUnit.MINUTES)
            .setConstraints(constraints(settings))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        val policy = if (update) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, policy, request)
    }

    private fun immediateRequest() =
        OneTimeWorkRequestBuilder<UsageSyncWorker>()
            .setConstraints(constraints(settingsStore.settings.value))
            .addTag(IMMEDIATE_WORK_NAME)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)

    fun enqueueImmediateSync(accountId: AccountId? = null) {
        val request = immediateRequest()
        if (accountId != null) request.addTag("$ACCOUNT_TAG${accountId.value}")
        // Coalesce alarms for the same account, including work waiting for Wi-Fi or a charger.
        val name = if (accountId == null) IMMEDIATE_WORK_NAME else "${IMMEDIATE_WORK_NAME}_${accountId.value}"
        workManager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request.build())
    }

    suspend fun onSettingsChanged(previous: AppSettings) {
        val settings = settingsStore.settings.value
        val constraintsChanged = settings.wifiOnly != previous.wifiOnly ||
            settings.batteryNotLow != previous.batteryNotLow || settings.chargingOnly != previous.chargingOnly
        if (constraintsChanged || settings.refreshInterval != previous.refreshInterval) {
            ensurePeriodicSync(update = true)
        }
        if (!constraintsChanged) return

        // Keep deferred reset refreshes and their account tags when the user changes the rules.
        for (work in workManager.getWorkInfosByTagFlow(IMMEDIATE_WORK_NAME).first()) {
            if (work.state != WorkInfo.State.ENQUEUED) continue
            val request = immediateRequest().setId(work.id)
            work.tags.forEach { request.addTag(it) }
            workManager.updateWork(request.build())
        }
    }

    fun cancelAll() {
        workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
        workManager.cancelAllWorkByTag(IMMEDIATE_WORK_NAME)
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
        val accountId = tags.firstOrNull { it.startsWith(ACCOUNT_TAG) }?.let { AccountId(it.removePrefix(ACCOUNT_TAG)) }
        val outcome = AppGraph.usageRepository.sync(accountId = accountId)
        return when (outcome) {
            SyncOutcome.Success, SyncOutcome.SignedOut, is SyncOutcome.Blocked -> Result.success()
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
