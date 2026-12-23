package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.alarms.ResetAlarmScheduler
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.AntigravityCredential
import com.vizzy.usagereminder.data.AntigravityUsageParser
import com.vizzy.usagereminder.data.ClaudeCredential
import com.vizzy.usagereminder.data.ClaudeUsageParser
import com.vizzy.usagereminder.data.CodexCredential
import com.vizzy.usagereminder.data.CodexUsageParser
import com.vizzy.usagereminder.data.InstallIdStore
import com.vizzy.usagereminder.data.OpenCodeGoCredential
import com.vizzy.usagereminder.data.OpenCodeGoUsageParser
import com.vizzy.usagereminder.data.ParsedUsage
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.ResetEvent
import com.vizzy.usagereminder.data.SettingsStore
import com.vizzy.usagereminder.data.StoredCredential
import com.vizzy.usagereminder.data.UsageParseException
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.UsageStateMachine
import com.vizzy.usagereminder.data.UsageStore
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.data.accountIdentifier
import com.vizzy.usagereminder.network.AntigravityCliClient
import com.vizzy.usagereminder.network.AntigravityCliOutcome
import com.vizzy.usagereminder.network.ClaudeApi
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

sealed interface SyncOutcome {
    data object Success : SyncOutcome
    data object SignedOut : SyncOutcome
    data class Failure(val message: String, val transient: Boolean) : SyncOutcome
}

class UsageRepository(
    private val codexApi: CodexApi,
    private val openCodeGoApi: OpenCodeGoApi,
    private val claudeApi: ClaudeApi,
    private val codexAuth: CodexAuthRepository,
    private val openCodeGoAuth: OpenCodeGoRepository,
    private val claudeAuth: ClaudeAuthRepository,
    private val antigravityAuth: AntigravityRepository,
    private val antigravityCli: AntigravityCliClient,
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
    val snapshots: StateFlow<Map<AccountId, UsageSnapshot>> = _snapshots.asStateFlow()

    fun connectedAccounts(): List<AccountRef> = buildList {
        addAll(codexAuth.currentCredentials().map { AccountRef(it.id, Provider.CODEX) })
        addAll(openCodeGoAuth.currentCredentials().map { AccountRef(it.id, Provider.OPENCODE_GO) })
        addAll(claudeAuth.currentCredentials().map { AccountRef(it.id, Provider.CLAUDE) })
        addAll(antigravityAuth.currentCredentials().map { AccountRef(it.id, Provider.ANTIGRAVITY) })
    }

    private fun isConnected(accountId: AccountId, provider: Provider): Boolean = when (provider) {
        Provider.CODEX -> codexAuth.currentCredential(accountId) != null
        Provider.OPENCODE_GO -> openCodeGoAuth.currentCredential(accountId) != null
        Provider.CLAUDE -> claudeAuth.currentCredential(accountId) != null
        Provider.ANTIGRAVITY -> antigravityAuth.currentCredential(accountId) != null
    }

    /**
     * Fetches usage for every connected account and applies it to widgets, alarms, and reset
     * detection. Set [notifyResets] to false for user-facing syncs (app open, manual refresh,
     * sign-in): the user already sees the updated usage, and reset events are still marked
     * handled so background syncs do not alert for the same reset later.
     */
    suspend fun sync(notifyResets: Boolean = true): SyncOutcome = syncMutex.withLock {
        val accounts = connectedAccounts()
        if (accounts.isEmpty()) return@withLock SyncOutcome.SignedOut
        var firstFailure: SyncOutcome.Failure? = null
        var anySuccess = false
        var anySignedOut = false
        for (account in accounts) {
            when (val outcome = syncAccountLocked(account, notifyResets)) {
                SyncOutcome.Success -> anySuccess = true
                SyncOutcome.SignedOut -> anySignedOut = true
                is SyncOutcome.Failure -> if (firstFailure == null) firstFailure = outcome
            }
        }
        firstFailure ?: if (anySuccess) SyncOutcome.Success else if (anySignedOut) SyncOutcome.SignedOut else SyncOutcome.Success
    }

    suspend fun syncAccount(account: AccountRef, notifyResets: Boolean = true): SyncOutcome =
        syncMutex.withLock { syncAccountLocked(account, notifyResets) }

    fun reloadSnapshot() {
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
    }

    /** Clears a stale error banner after a fresh sign-in/connection, before the first sync completes. */
    fun clearError(accountId: AccountId) {
        val snapshot = usageStore.load(accountId)
        if (snapshot.lastError == null) return
        usageStore.update(accountId) { it.copy(lastError = null) }
        _snapshots.value = usageStore.loadAll()
    }

    /** Cancels an account's alarms and wipes its stored usage data. */
    fun clearAccount(accountId: AccountId, provider: Provider) {
        val snapshot = usageStore.load(accountId)
        alarmScheduler.cancelAccount(accountId, provider, snapshot.windows.keys)
        usageStore.clear(accountId)
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
    }

    /** Re-schedules alarms from the last known state (after settings or permissions change). */
    fun rescheduleAlarms() {
        val settings = settingsStore.settings.value
        for (account in connectedAccounts()) {
            alarmScheduler.rescheduleAll(
                accountId = account.id,
                provider = account.provider,
                windows = usageStore.load(account.id).windows,
                settings = settings,
            )
        }
    }

    private suspend fun syncAccountLocked(account: AccountRef, notifyResets: Boolean): SyncOutcome =
        when (account.provider) {
            Provider.CODEX -> syncCodex(account, notifyResets)
            Provider.OPENCODE_GO -> syncOpenCodeGo(account, notifyResets)
            Provider.CLAUDE -> syncClaude(account, notifyResets)
            Provider.ANTIGRAVITY -> syncAntigravity(account, notifyResets)
        }

    private suspend fun syncCodex(account: AccountRef, notifyResets: Boolean): SyncOutcome {
        if (codexAuth.currentCredential(account.id) == null) return SyncOutcome.SignedOut
        return try {
            var credential = codexAuth.getValidAccessToken(account.id)
            var result = codexApi.fetchUsage(credential.accessToken, credential.accountId)
            if (result is UsageFetchResult.Unauthorized) {
                credential = codexAuth.getValidAccessToken(
                    accountId = account.id,
                    forceRefresh = true,
                    refreshReason = CodexAuthRepository.REASON_UNAUTHORIZED,
                )
                result = codexApi.fetchUsage(credential.accessToken, credential.accountId)
                if (result is UsageFetchResult.Unauthorized) {
                    codexAuth.signOut(account.id)
                    return handleSessionExpired(account)
                }
            }
            when (result) {
                is UsageFetchResult.Success -> {
                    val parsed = CodexUsageParser.parse(result.body, System.currentTimeMillis())
                    applyUsage(account, parsed, notifyResets)
                }
                is UsageFetchResult.Unauthorized -> {
                    codexAuth.signOut(account.id)
                    handleSessionExpired(account)
                }
                is UsageFetchResult.HttpError -> recordFailure(
                    account = account,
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
            handleSessionExpired(account)
        } catch (e: IOException) {
            recordFailure(account, e.message ?: "Network error. Will retry automatically.", transient = true)
        } catch (e: Exception) {
            recordFailure(
                account,
                e.message ?: "Something went wrong while refreshing usage.",
                transient = false,
            )
        }
    }

    private suspend fun syncClaude(account: AccountRef, notifyResets: Boolean): SyncOutcome {
        if (claudeAuth.currentCredential(account.id) == null) return SyncOutcome.SignedOut
        return try {
            var credential = claudeAuth.getValidAccessToken(account.id)
            var result = claudeApi.fetchUsage(credential.accessToken)
            if (result is UsageFetchResult.Unauthorized) {
                credential = claudeAuth.getValidAccessToken(
                    accountId = account.id,
                    forceRefresh = true,
                )
                result = claudeApi.fetchUsage(credential.accessToken)
                if (result is UsageFetchResult.Unauthorized) {
                    claudeAuth.signOut(account.id)
                    return handleSessionExpired(account)
                }
            }
            when (result) {
                is UsageFetchResult.Success -> {
                    val parsed = try {
                        ClaudeUsageParser.parse(result.body, System.currentTimeMillis())
                    } catch (_: UsageParseException) {
                        return recordFailure(
                            account = account,
                            message = "Claude returned an unexpected usage response. Will retry automatically.",
                            transient = true,
                        )
                    }
                    // Optional metadata: the plan can change under a long-lived credential, and a
                    // failed probe keeps the last stored plan.
                    val plan = try {
                        withTimeoutOrNull(PROFILE_TIMEOUT_MS) {
                            claudeApi.fetchProfilePlan(credential.accessToken)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (plan != null) claudeAuth.updatePlanType(account.id, plan)
                    applyUsage(account, parsed.copy(planType = plan ?: parsed.planType), notifyResets)
                }
                is UsageFetchResult.Unauthorized -> {
                    claudeAuth.signOut(account.id)
                    handleSessionExpired(account)
                }
                is UsageFetchResult.HttpError -> recordFailure(
                    account = account,
                    message = if (result.status == 429) {
                        "Claude is rate limiting requests. Will retry automatically."
                    } else {
                        "Claude returned HTTP ${result.status}."
                    },
                    transient = result.status >= 500 || result.status == 429,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            handleSessionExpired(account)
        } catch (e: IOException) {
            recordFailure(account, e.message ?: "Network error. Will retry automatically.", transient = true)
        } catch (e: Exception) {
            recordFailure(
                account,
                e.message ?: "Something went wrong while refreshing usage.",
                transient = false,
            )
        }
    }

    private suspend fun syncAntigravity(account: AccountRef, notifyResets: Boolean): SyncOutcome {
        if (antigravityAuth.currentCredential(account.id) == null) return SyncOutcome.SignedOut
        return try {
            when (val outcome = antigravityCli.fetchUsage()) {
                is AntigravityCliOutcome.Unavailable -> recordFailure(
                    account = account,
                    message = outcome.message,
                    transient = outcome.transient,
                )

                is AntigravityCliOutcome.Usage -> {
                    val parsed = try {
                        AntigravityUsageParser.parse(outcome.stdout, System.currentTimeMillis())
                    } catch (_: UsageParseException) {
                        return recordFailure(
                            account = account,
                            message = "Antigravity returned an unexpected usage response. Will retry automatically.",
                            transient = true,
                        )
                    }
                    applyUsage(account, parsed, notifyResets)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordFailure(
                account = account,
                message = e.message ?: "Something went wrong while refreshing Antigravity usage.",
                transient = true,
            )
        }
    }

    private suspend fun syncOpenCodeGo(account: AccountRef, notifyResets: Boolean): SyncOutcome {
        val credential = openCodeGoAuth.currentCredential(account.id) ?: return SyncOutcome.SignedOut
        return try {
            when (val result = openCodeGoApi.fetchUsage(credential.apiKey, installIdStore.getOrCreate())) {
                is UsageFetchResult.Success -> {
                    val parsed = try {
                        OpenCodeGoUsageParser.parse(result.body, System.currentTimeMillis())
                    } catch (_: UsageParseException) {
                        return recordFailure(
                            account = account,
                            message = "OpenCode Go returned an unexpected usage response. Will retry automatically.",
                            transient = true,
                        )
                    }
                    applyUsage(account, parsed, notifyResets)
                }
                is UsageFetchResult.Unauthorized -> {
                    val detail = result.message?.takeUnless { it.equals("Unauthorized", ignoreCase = true) }
                    recordFailure(
                        account = account,
                        message = detail ?: if (result.status == 403) {
                            "OpenCode Go subscription required on this account."
                        } else {
                            "OpenCode Go rejected this API key. Check that it is valid and active."
                        },
                        transient = false,
                    )
                }
                is UsageFetchResult.HttpError -> recordFailure(
                    account = account,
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
            recordFailure(account, e.message ?: "Network error. Will retry automatically.", transient = true)
        } catch (e: Exception) {
            recordFailure(
                account,
                e.message ?: "Something went wrong while refreshing usage.",
                transient = false,
            )
        }
    }

    private fun handleSessionExpired(account: AccountRef): SyncOutcome {
        alarmScheduler.cancelAccount(account.id, account.provider, usageStore.load(account.id).windows.keys)
        settingsStore.clearAccount(account.id)
        usageStore.update(account.id) { it.copy(lastError = sessionExpiredMessage(account.provider)) }
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
        return SyncOutcome.SignedOut
    }

    private fun recordFailure(account: AccountRef, message: String, transient: Boolean): SyncOutcome.Failure {
        usageStore.update(account.id) { it.copy(lastError = message) }
        _snapshots.value = usageStore.loadAll()
        // Re-render even when offline so a passed reset time stops showing a stale clock.
        notifyWidgetsChanged()
        return SyncOutcome.Failure(message, transient)
    }

    private fun applyUsage(account: AccountRef, parsed: ParsedUsage, notifyResets: Boolean): SyncOutcome {
        // Guard against a sync that was already in flight when the user disconnected.
        if (!isConnected(account.id, account.provider)) return SyncOutcome.SignedOut
        val now = System.currentTimeMillis()
        val settings = settingsStore.settings.value
        val events = mutableListOf<ResetEvent>()
        val storedCredential: StoredCredential? = when (account.provider) {
            Provider.CODEX -> codexAuth.currentCredential(account.id)
            Provider.OPENCODE_GO -> openCodeGoAuth.currentCredential(account.id)
            Provider.CLAUDE -> claudeAuth.currentCredential(account.id)
            Provider.ANTIGRAVITY -> antigravityAuth.currentCredential(account.id)
        }
        val credentialPlanType = when (storedCredential) {
            is CodexCredential -> storedCredential.planType
            is ClaudeCredential -> storedCredential.planType
            is AntigravityCredential -> null
            else -> null
        }
        val credentialEmail = when (storedCredential) {
            is CodexCredential -> storedCredential.email
            is ClaudeCredential -> storedCredential.email
            is AntigravityCredential -> storedCredential.email
            else -> null
        }

        val removedWindowIds = mutableListOf<String>()
        val updated = usageStore.update(account.id) { prev ->
            val windows = prev.windows.toMutableMap()
            for (parsedWindow in parsed.windows.values) {
                val windowId = parsedWindow.id
                val reduction = UsageStateMachine.reduce(
                    windowId = windowId,
                    kind = parsedWindow.kind,
                    groupName = parsedWindow.groupName,
                    order = parsedWindow.order,
                    prev = windows[windowId],
                    observation = parsedWindow.observation,
                    nowMs = now,
                )
                windows[windowId] = reduction.state
                reduction.event?.let { events += it }
            }
            if (account.provider == Provider.ANTIGRAVITY) {
                // Antigravity groups come from the live CLI response; drop limits no longer reported.
                val staleIds = windows.keys.filter { it !in parsed.windows.keys }
                staleIds.forEach { windows.remove(it) }
                removedWindowIds += staleIds
            }
            prev.copy(
                planType = parsed.planType ?: prev.planType ?: credentialPlanType,
                email = credentialEmail ?: prev.email,
                windows = windows,
                resetCredits = parsed.resetCredits ?: prev.resetCredits,
                lastUpdatedAtMs = now,
                lastError = null,
            )
        }
        _snapshots.value = usageStore.loadAll()
        notifyWidgetsChanged()
        if (account.provider == Provider.CODEX) codexAuth.updatePlanType(account.id, parsed.planType)
        removedWindowIds.forEach { alarmScheduler.cancelWindow(account.id, account.provider, it) }
        alarmScheduler.rescheduleAll(account.id, account.provider, updated.windows, settings, now)

        // UI-triggered syncs and anything while the app is visible stay silent: the user can
        // already see the fresh usage on screen. Events are still recorded by the state machine
        // (notifiedResetAtMs), so later background syncs will not alert for the same reset.
        if (notifyResets && !isAppInForeground() && !settings.isNotificationMutedAt(now)) {
            val accountLabel = when (account.provider) {
                Provider.CODEX -> (storedCredential as? CodexCredential)?.accountIdentifier(updated)
                Provider.OPENCODE_GO ->
                    (storedCredential as? OpenCodeGoCredential)?.accountIdentifier(updated)
                Provider.CLAUDE -> (storedCredential as? ClaudeCredential)?.accountIdentifier(updated)
                Provider.ANTIGRAVITY ->
                    (storedCredential as? AntigravityCredential)?.accountIdentifier(updated)
            }
            for (event in events) {
                if (!settings.isReminderEnabled(account.id, event.windowId)) continue
                if (!UsageStateMachine.shouldNotify(event, settings.onlyWhenLimitHit)) continue
                notifier.notifyReset(
                    accountId = account.id,
                    provider = account.provider,
                    windowId = event.windowId,
                    kind = event.kind,
                    groupName = event.groupName,
                    accountLabel = accountLabel,
                )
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
        private const val PROFILE_TIMEOUT_MS = 5_000L

        fun sessionExpiredMessage(provider: Provider): String = when (provider) {
            Provider.CODEX -> "Your ChatGPT session has expired. Please sign in again."
            Provider.CLAUDE -> ClaudeAuthRepository.CLAUDE_SESSION_EXPIRED_MESSAGE
            Provider.OPENCODE_GO -> "Your OpenCode Go key is no longer valid. Connect a new key."
            Provider.ANTIGRAVITY ->
                "Your Antigravity link needs attention. Open Termux and run agy login --no-browser."
        }
    }
}
