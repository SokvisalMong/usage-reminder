package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.alarms.ResetAlarmScheduler
import com.vizzy.usagereminder.data.CodexUsageParser
import com.vizzy.usagereminder.data.InstallIdStore
import com.vizzy.usagereminder.data.OpenCodeGoUsageParser
import com.vizzy.usagereminder.data.ParsedUsage
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.ResetEvent
import com.vizzy.usagereminder.data.SettingsStore
import com.vizzy.usagereminder.data.UsageParseException
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.UsageStateMachine
import com.vizzy.usagereminder.data.UsageStore
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.network.CodexApi
import com.vizzy.usagereminder.network.OpenCodeGoApi
import com.vizzy.usagereminder.network.UsageFetchResult
import com.vizzy.usagereminder.notifications.ResetNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

sealed interface SyncOutcome {
    data object Success : SyncOutcome
    data object SignedOut : SyncOutcome
    data class Failure(val message: String, val transient: Boolean) : SyncOutcome
}

class UsageRepository(
    private val codexApi: CodexApi,
    private val openCodeGoApi: OpenCodeGoApi,
    private val codexAuth: CodexAuthRepository,
    private val openCodeGoAuth: OpenCodeGoRepository,
    private val installIdStore: InstallIdStore,
    private val usageStore: UsageStore,
    private val settingsStore: SettingsStore,
    private val notifier: ResetNotifier,
    private val alarmScheduler: ResetAlarmScheduler,
    private val onWidgetsChanged: () -> Unit = {},
    private val isAppInForeground: () -> Boolean = { false },
) {
    private val syncMutex = Mutex()
    private val _snapshots = MutableStateFlow(usageStore.loadAll())
    val snapshots: StateFlow<Map<Provider, UsageSnapshot>> = _snapshots.asStateFlow()

    fun isConnected(provider: Provider): Boolean = when (provider) {
        Provider.CODEX -> codexAuth.currentCredential() != null
        Provider.OPENCODE_GO -> openCodeGoAuth.currentCredential() != null
    }

    fun connectedProviders(): List<Provider> = Provider.entries.filter { isConnected(it) }

    /**
     * Fetches usage for every connected provider and applies it to widgets, alarms, and reset
     * detection. Set [notifyResets] to false for user-facing syncs (app open, manual refresh,
     * sign-in): the user already sees the updated usage, and reset events are still marked
     * handled so background syncs do not alert for the same reset later.
     */
    suspend fun sync(notifyResets: Boolean = true): SyncOutcome = syncMutex.withLock {
        val providers = connectedProviders()
        if (providers.isEmpty()) return@withLock SyncOutcome.SignedOut
        var firstFailure: SyncOutcome.Failure? = null
        var anySuccess = false
        var anySignedOut = false
        for (provider in providers) {
            when (val outcome = syncProviderLocked(provider, notifyResets)) {
                SyncOutcome.Success -> anySuccess = true
                SyncOutcome.SignedOut -> anySignedOut = true
                is SyncOutcome.Failure -> if (firstFailure == null) firstFailure = outcome
            }
        }
        firstFailure ?: if (anySuccess) SyncOutcome.Success else if (anySignedOut) SyncOutcome.SignedOut else SyncOutcome.Success
    }

    suspend fun syncProvider(provider: Provider, notifyResets: Boolean = true): SyncOutcome =
        syncMutex.withLock { syncProviderLocked(provider, notifyResets) }

    fun reloadSnapshot() {
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
    }

    /** Clears a stale error banner after a fresh sign-in/connection, before the first sync completes. */
    fun clearError(provider: Provider) {
        val snapshot = usageStore.load(provider)
        if (snapshot.lastError == null) return
        usageStore.update(provider) { it.copy(lastError = null) }
        _snapshots.value = usageStore.loadAll()
    }

    /** Cancels a provider's alarms and wipes its stored usage data. */
    fun clearProvider(provider: Provider) {
        alarmScheduler.cancelProvider(provider)
        usageStore.clear(provider)
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
    }

    /** Cancels alarms and wipes all stored usage data. Used when every provider is removed. */
    fun clearAll() {
        alarmScheduler.cancelAll()
        usageStore.clearAll()
        _snapshots.value = emptyMap()
        notifyWidgetsChanged()
    }

    /** Re-schedules alarms from the last known state (after settings or permissions change). */
    fun rescheduleAlarms() {
        val settings = settingsStore.settings.value
        alarmScheduler.cancelAll()
        for (provider in connectedProviders()) {
            alarmScheduler.rescheduleAll(provider, usageStore.load(provider).windows, settings)
        }
    }

    private suspend fun syncProviderLocked(provider: Provider, notifyResets: Boolean): SyncOutcome =
        when (provider) {
            Provider.CODEX -> syncCodex(notifyResets)
            Provider.OPENCODE_GO -> syncOpenCodeGo(notifyResets)
        }

    private suspend fun syncCodex(notifyResets: Boolean): SyncOutcome {
        if (codexAuth.currentCredential() == null) return SyncOutcome.SignedOut
        return try {
            var credential = codexAuth.getValidAccessToken()
            var result = codexApi.fetchUsage(credential.accessToken, credential.accountId)
            if (result is UsageFetchResult.Unauthorized) {
                credential = codexAuth.getValidAccessToken(
                    forceRefresh = true,
                    refreshReason = CodexAuthRepository.REASON_UNAUTHORIZED,
                )
                result = codexApi.fetchUsage(credential.accessToken, credential.accountId)
                if (result is UsageFetchResult.Unauthorized) {
                    codexAuth.signOut()
                    return handleSessionExpired(Provider.CODEX)
                }
            }
            when (result) {
                is UsageFetchResult.Success -> {
                    val parsed = CodexUsageParser.parse(result.body, System.currentTimeMillis())
                    applyUsage(Provider.CODEX, parsed, notifyResets)
                }
                is UsageFetchResult.Unauthorized -> {
                    codexAuth.signOut()
                    handleSessionExpired(Provider.CODEX)
                }
                is UsageFetchResult.HttpError -> recordFailure(
                    provider = Provider.CODEX,
                    message = if (result.status == 429) {
                        "Usage service is rate limiting requests. Will retry automatically."
                    } else {
                        "Usage service returned HTTP ${result.status}."
                    },
                    transient = result.status >= 500 || result.status == 429,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            handleSessionExpired(Provider.CODEX)
        } catch (e: IOException) {
            recordFailure(Provider.CODEX, e.message ?: "Network error. Will retry automatically.", transient = true)
        } catch (e: Exception) {
            recordFailure(
                Provider.CODEX,
                e.message ?: "Something went wrong while refreshing usage.",
                transient = false,
            )
        }
    }

    private suspend fun syncOpenCodeGo(notifyResets: Boolean): SyncOutcome {
        val credential = openCodeGoAuth.currentCredential() ?: return SyncOutcome.SignedOut
        return try {
            when (val result = openCodeGoApi.fetchUsage(credential.apiKey, installIdStore.getOrCreate())) {
                is UsageFetchResult.Success -> {
                    val parsed = try {
                        OpenCodeGoUsageParser.parse(result.body, System.currentTimeMillis())
                    } catch (_: UsageParseException) {
                        return recordFailure(
                            provider = Provider.OPENCODE_GO,
                            message = "OpenCode Go returned an unexpected usage response. Will retry automatically.",
                            transient = true,
                        )
                    }
                    applyUsage(Provider.OPENCODE_GO, parsed, notifyResets)
                }
                is UsageFetchResult.Unauthorized -> {
                    val detail = result.message?.takeUnless { it.equals("Unauthorized", ignoreCase = true) }
                    recordFailure(
                        provider = Provider.OPENCODE_GO,
                        message = detail ?: if (result.status == 403) {
                            "OpenCode Go subscription required on this account."
                        } else {
                            "OpenCode Go rejected this API key. Check that it is valid and active."
                        },
                        transient = false,
                    )
                }
                is UsageFetchResult.HttpError -> recordFailure(
                    provider = Provider.OPENCODE_GO,
                    message = if (result.status == 429) {
                        "OpenCode Go is rate limiting requests. Will retry automatically."
                    } else {
                        "OpenCode Go returned HTTP ${result.status}."
                    },
                    transient = result.status >= 500 || result.status == 429,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            recordFailure(Provider.OPENCODE_GO, e.message ?: "Network error. Will retry automatically.", transient = true)
        } catch (e: Exception) {
            recordFailure(
                Provider.OPENCODE_GO,
                e.message ?: "Something went wrong while refreshing usage.",
                transient = false,
            )
        }
    }

    private fun handleSessionExpired(provider: Provider): SyncOutcome {
        alarmScheduler.cancelProvider(provider)
        usageStore.update(provider) { it.copy(lastError = SESSION_EXPIRED_MESSAGE) }
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
        return SyncOutcome.SignedOut
    }

    private fun recordFailure(provider: Provider, message: String, transient: Boolean): SyncOutcome.Failure {
        usageStore.update(provider) { it.copy(lastError = message) }
        _snapshots.value = usageStore.loadAll()
        // Re-render even when offline so a passed reset time stops showing a stale clock.
        notifyWidgetsChanged()
        return SyncOutcome.Failure(message, transient)
    }

    private fun applyUsage(provider: Provider, parsed: ParsedUsage, notifyResets: Boolean): SyncOutcome {
        // Guard against a sync that was already in flight when the user disconnected.
        if (!isConnected(provider)) return SyncOutcome.SignedOut
        val now = System.currentTimeMillis()
        val settings = settingsStore.settings.value
        val events = mutableListOf<ResetEvent>()
        val codexCredential = if (provider == Provider.CODEX) codexAuth.currentCredential() else null

        val updated = usageStore.update(provider) { prev ->
            val windows = prev.windows.toMutableMap()
            for (kind in provider.windows) {
                val observation = parsed.windows[kind] ?: continue
                val reduction = UsageStateMachine.reduce(kind, windows[kind], observation, now)
                windows[kind] = reduction.state
                reduction.event?.let { events += it }
            }
            prev.copy(
                planType = parsed.planType ?: prev.planType ?: codexCredential?.planType,
                email = prev.email ?: codexCredential?.email,
                windows = windows,
                resetCredits = parsed.resetCredits ?: prev.resetCredits,
                lastUpdatedAtMs = now,
                lastError = null,
            )
        }
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
        if (provider == Provider.CODEX) codexAuth.updatePlanType(parsed.planType)
        alarmScheduler.rescheduleAll(provider, updated.windows, settings, now)

        // UI-triggered syncs and anything while the app is visible stay silent: the user can
        // already see the fresh usage on screen. Events are still recorded by the state machine
        // (notifiedResetAtMs), so later background syncs will not alert for the same reset.
        if (notifyResets && !isAppInForeground()) {
            for (event in events) {
                if (!settings.isReminderEnabled(provider, event.kind)) continue
                if (!UsageStateMachine.shouldNotify(event, settings.onlyWhenLimitHit)) continue
                notifier.notifyReset(provider, event.kind)
            }
        }
        return SyncOutcome.Success
    }

    private fun notifyWidgetsChanged() {
        // Widget rendering must never make a sync fail.
        try {
            onWidgetsChanged()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val SESSION_EXPIRED_MESSAGE = "Your ChatGPT session has expired. Please sign in again."
    }
}
