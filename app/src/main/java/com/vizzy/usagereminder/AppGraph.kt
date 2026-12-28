package com.vizzy.usagereminder

import android.annotation.SuppressLint
import android.content.Context
import com.vizzy.usagereminder.alarms.ResetAlarmScheduler
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.AccountSummary
import com.vizzy.usagereminder.data.AuthStore
import com.vizzy.usagereminder.data.InstallIdStore
import com.vizzy.usagereminder.data.SettingsStore
import com.vizzy.usagereminder.data.StoredCredential
import com.vizzy.usagereminder.data.UsageStore
import com.vizzy.usagereminder.data.sortedForDisplay
import com.vizzy.usagereminder.data.toSummary
import com.vizzy.usagereminder.network.AntigravityCliClient
import com.vizzy.usagereminder.network.ClaudeApi
import com.vizzy.usagereminder.network.CodexApi
import com.vizzy.usagereminder.network.OpenCodeGoApi
import com.vizzy.usagereminder.network.UsageNetwork
import com.vizzy.usagereminder.notifications.ResetNotifier
import com.vizzy.usagereminder.repository.AntigravityRepository
import com.vizzy.usagereminder.repository.ClaudeAuthRepository
import com.vizzy.usagereminder.repository.CodexAuthRepository
import com.vizzy.usagereminder.repository.OpenCodeGoRepository
import com.vizzy.usagereminder.repository.UsageRepository
import com.vizzy.usagereminder.update.UpdateRepository
import com.vizzy.usagereminder.widget.UsageWidgetProvider
import com.vizzy.usagereminder.work.SyncScheduler

/**
 * Tiny manual dependency graph. Single-process app, so everything is created once and shared
 * between the UI, WorkManager workers, and alarm receivers.
 */
@SuppressLint("StaticFieldLeak") // Holds only application-context singletons for the process lifetime.
object AppGraph {
    private val initLock = Any()

    @Volatile
    private var initialized = false

    /** Set by [MainActivity] while it is visible so foreground syncs/alarms skip notifications. */
    @Volatile
    var appInForeground: Boolean = false

    lateinit var authStore: AuthStore
        private set
    lateinit var installIdStore: InstallIdStore
        private set
    lateinit var usageStore: UsageStore
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var usageNetwork: UsageNetwork
        private set
    lateinit var api: CodexApi
        private set
    lateinit var openCodeGoApi: OpenCodeGoApi
        private set
    lateinit var claudeApi: ClaudeApi
        private set
    lateinit var antigravityCli: AntigravityCliClient
        private set
    lateinit var authRepository: CodexAuthRepository
        private set
    lateinit var openCodeGoRepository: OpenCodeGoRepository
        private set
    lateinit var claudeAuthRepository: ClaudeAuthRepository
        private set
    lateinit var antigravityRepository: AntigravityRepository
        private set
    lateinit var notifier: ResetNotifier
        private set
    lateinit var alarmScheduler: ResetAlarmScheduler
        private set
    lateinit var syncScheduler: SyncScheduler
        private set
    lateinit var usageRepository: UsageRepository
        private set
    lateinit var updateRepository: UpdateRepository
        private set

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            val appContext = context.applicationContext
            authStore = AuthStore(appContext)
            installIdStore = InstallIdStore(appContext)
            usageStore = UsageStore(appContext)
            settingsStore = SettingsStore(appContext)
            usageNetwork = UsageNetwork(appContext, settingsStore)
            api = CodexApi()
            openCodeGoApi = OpenCodeGoApi()
            claudeApi = ClaudeApi()
            antigravityCli = AntigravityCliClient(appContext)
            authRepository = CodexAuthRepository(api, authStore)
            openCodeGoRepository = OpenCodeGoRepository(
                api = openCodeGoApi,
                authStore = authStore,
                network = usageNetwork,
                installIdProvider = { installIdStore.getOrCreate() },
            )
            claudeAuthRepository = ClaudeAuthRepository(claudeApi, authStore)
            antigravityRepository = AntigravityRepository(authStore, antigravityCli, usageNetwork)
            notifier = ResetNotifier(appContext)
            alarmScheduler = ResetAlarmScheduler(appContext)
            syncScheduler = SyncScheduler(appContext, settingsStore)
            usageRepository = UsageRepository(
                codexApi = api,
                openCodeGoApi = openCodeGoApi,
                claudeApi = claudeApi,
                codexAuth = authRepository,
                openCodeGoAuth = openCodeGoRepository,
                claudeAuth = claudeAuthRepository,
                antigravityAuth = antigravityRepository,
                antigravityCli = antigravityCli,
                installIdStore = installIdStore,
                usageStore = usageStore,
                settingsStore = settingsStore,
                network = usageNetwork,
                notifier = notifier,
                alarmScheduler = alarmScheduler,
                onWidgetsChanged = { UsageWidgetProvider.updateAll(appContext) },
                onAllSignedOut = syncScheduler::cancelAll,
                isAppInForeground = { appInForeground },
            )
            updateRepository = UpdateRepository(appContext)
            initialized = true
        }
    }

    fun connectedAccounts(): List<AccountRef> = usageRepository.connectedAccounts()

    fun credentialFor(accountId: AccountId): StoredCredential? =
        authRepository.currentCredential(accountId)
            ?: openCodeGoRepository.currentCredential(accountId)
            ?: claudeAuthRepository.currentCredential(accountId)
            ?: antigravityRepository.currentCredential(accountId)

    fun connectedAccountSummaries(): List<AccountSummary> {
        val snapshots = usageStore.loadAll()
        val credentials: List<StoredCredential> =
            authRepository.currentCredentials() +
                openCodeGoRepository.currentCredentials() +
                claudeAuthRepository.currentCredentials() +
                antigravityRepository.currentCredentials()
        return credentials.map { it.toSummary(snapshots[it.id]) }.sortedForDisplay()
    }
}
