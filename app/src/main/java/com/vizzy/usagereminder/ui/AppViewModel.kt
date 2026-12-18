package com.vizzy.usagereminder.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.BuildConfig
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.CodexCredential
import com.vizzy.usagereminder.data.OpenCodeGoCredential
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.network.CodexApiException
import com.vizzy.usagereminder.network.DeviceCode
import com.vizzy.usagereminder.network.DevicePollResult
import com.vizzy.usagereminder.repository.OpenCodeGoApiException
import com.vizzy.usagereminder.repository.SessionExpiredException
import com.vizzy.usagereminder.repository.SyncOutcome
import com.vizzy.usagereminder.update.ApkInstaller
import com.vizzy.usagereminder.update.InstallResult
import com.vizzy.usagereminder.update.UpdateException
import com.vizzy.usagereminder.update.UpdateInfo
import com.vizzy.usagereminder.util.Formatters
import com.vizzy.usagereminder.widget.UsageWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

enum class Screen { HOME, SIGN_IN, SETTINGS, OPENCODE_GO_KEY }

data class SignInUiState(
    val inProgress: Boolean = false,
    val deviceCode: DeviceCode? = null,
    val error: String? = null,
)

data class OpenCodeGoConnectUiState(
    val inProgress: Boolean = false,
    val error: String? = null,
)

data class ProviderAccount(
    val provider: Provider,
    val identifier: String,
    val planLabel: String?,
)

data class AppUiState(
    val screen: Screen = Screen.HOME,
    val connectedProviders: List<Provider> = emptyList(),
    val activeProvider: Provider = Provider.CODEX,
    val accounts: Map<Provider, ProviderAccount> = emptyMap(),
    val snapshot: UsageSnapshot = UsageSnapshot(),
    val settings: AppSettings = AppSettings(),
    val refreshing: Boolean = false,
    val signIn: SignInUiState = SignInUiState(),
    val openCodeGoConnect: OpenCodeGoConnectUiState = OpenCodeGoConnectUiState(),
    val message: String? = null,
    val update: UpdateUiState = UpdateUiState.Idle,
    val welcomeError: String? = null,
)

/** Manual-only GitHub update flow shown in Settings. */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val latestVersionName: String?) : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo, val progress: Float?) : UpdateUiState
    data class ReadyToInstall(val info: UpdateInfo) : UpdateUiState
    data class Failed(val message: String, val retryDownload: Boolean = false) : UpdateUiState
}

private data class AccountFlows(
    val codex: CodexCredential?,
    val openCodeGo: OpenCodeGoCredential?,
    val snapshots: Map<Provider, UsageSnapshot>,
)

private data class TransientUiState(
    val refreshing: Boolean,
    val signIn: SignInUiState,
    val openCodeGoConnect: OpenCodeGoConnectUiState,
    val message: String?,
    val update: UpdateUiState,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = AppGraph

    private val _screen = MutableStateFlow(Screen.HOME)
    private val _refreshing = MutableStateFlow(false)
    private val _signIn = MutableStateFlow(SignInUiState())
    private val _openCodeGoConnect = MutableStateFlow(OpenCodeGoConnectUiState())
    private val _message = MutableStateFlow<String?>(null)
    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)

    private var signInJob: Job? = null
    private var openCodeGoJob: Job? = null
    private var updateJob: Job? = null
    private var pendingUpdate: UpdateInfo? = null

    private val accountFlows = combine(
        graph.authRepository.credential,
        graph.openCodeGoRepository.credential,
        graph.usageRepository.snapshots,
    ) { codex, openCodeGo, snapshots -> AccountFlows(codex, openCodeGo, snapshots) }

    private val transientState = combine(
        _refreshing,
        _signIn,
        _openCodeGoConnect,
        _message,
        _updateState,
    ) { refreshing, signIn, openCodeGoConnect, message, update ->
        TransientUiState(refreshing, signIn, openCodeGoConnect, message, update)
    }

    val uiState: StateFlow<AppUiState> = combine(
        _screen,
        accountFlows,
        graph.settingsStore.settings,
        graph.settingsStore.activeProvider,
        transientState,
    ) { screen, accounts, settings, activePreference, transient ->
        buildUiState(screen, accounts, settings, activePreference, transient)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildInitialUiState(),
    )

    init {
        if (graph.connectedProviders().isNotEmpty()) {
            graph.syncScheduler.ensurePeriodicSync()
            syncProviders(graph.connectedProviders(), reportActiveFailure = false)
        }
    }

    fun navigate(screen: Screen) {
        _screen.value = screen
    }

    fun showMessage(message: String) {
        _message.value = message
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun selectProvider(provider: Provider) {
        if (graph.isProviderConnected(provider)) {
            graph.settingsStore.setActiveProvider(provider)
        }
    }

    fun refresh() {
        val connected = graph.connectedProviders()
        if (connected.isEmpty()) return
        syncProviders(listOf(currentActiveProvider()), reportActiveFailure = true)
    }

    private fun syncProviders(providers: List<Provider>, reportActiveFailure: Boolean) {
        if (providers.isEmpty()) return
        viewModelScope.launch {
            _refreshing.value = true
            try {
                var failure: Pair<Provider, String>? = null
                for (provider in providers) {
                    when (val outcome = graph.usageRepository.syncProvider(provider, notifyResets = false)) {
                        is SyncOutcome.Failure -> failure = provider to outcome.message
                        SyncOutcome.Success, SyncOutcome.SignedOut -> Unit
                    }
                }
                val active = currentActiveProvider()
                val activeFailure = failure?.takeIf { it.first == active }
                if (reportActiveFailure && activeFailure != null) {
                    _message.value = activeFailure.second
                }
            } finally {
                _refreshing.value = false
            }
        }
    }

    private fun currentActiveProvider(): Provider {
        val connected = graph.connectedProviders()
        val preferred = graph.settingsStore.activeProvider.value
        return if (preferred in connected) preferred else connected.firstOrNull() ?: Provider.CODEX
    }

    // ---- ChatGPT Codex sign-in (device code) -------------------------------------------------

    fun beginSignIn() {
        signInJob?.cancel()
        _signIn.value = SignInUiState(inProgress = true)
        _screen.value = Screen.SIGN_IN
        signInJob = viewModelScope.launch {
            try {
                val code = graph.authRepository.requestDeviceCode()
                _signIn.value = SignInUiState(inProgress = true, deviceCode = code)
                val pollIntervalMs = code.intervalSeconds * 1000L + 3_000L
                val deadline = System.currentTimeMillis() + (code.expiresInSeconds ?: DEFAULT_CODE_LIFETIME_SECONDS) * 1000L
                var polls = 0
                while (isActive && polls < MAX_POLLS && System.currentTimeMillis() < deadline) {
                    delay(if (polls == 0) minOf(pollIntervalMs, 5_000L) else pollIntervalMs)
                    when (val result = graph.authRepository.pollDeviceToken(code.deviceAuthId, code.userCode)) {
                        DevicePollResult.Pending -> polls++
                        is DevicePollResult.Authorized -> {
                            graph.authRepository.completeSignIn(result.authorizationCode, result.codeVerifier)
                            onSignedIn()
                            return@launch
                        }
                    }
                }
                _signIn.value = SignInUiState(error = "The sign-in code expired. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                _signIn.value = SignInUiState(error = e.message)
            } catch (e: CodexApiException) {
                _signIn.value = SignInUiState(error = e.message ?: "Sign-in failed. Please try again.")
            } catch (e: IOException) {
                _signIn.value = SignInUiState(error = e.message ?: "Network error during sign-in. Please try again.")
            } catch (e: Exception) {
                _signIn.value = SignInUiState(error = e.message ?: "Sign-in failed. Please try again.")
            }
        }
    }

    fun retrySignIn() = beginSignIn()

    fun cancelSignIn() {
        signInJob?.cancel()
        signInJob = null
        _signIn.value = SignInUiState()
        _screen.value = Screen.HOME
    }

    private fun onSignedIn() {
        _signIn.value = SignInUiState()
        onProviderConnected(Provider.CODEX)
    }

    // ---- OpenCode Go API key ----------------------------------------------------------------

    fun beginOpenCodeGoConnect() {
        openCodeGoJob?.cancel()
        openCodeGoJob = null
        _openCodeGoConnect.value = OpenCodeGoConnectUiState()
        _screen.value = Screen.OPENCODE_GO_KEY
    }

    fun connectOpenCodeGo(apiKey: String) {
        if (_openCodeGoConnect.value.inProgress) return
        openCodeGoJob?.cancel()
        _openCodeGoConnect.value = OpenCodeGoConnectUiState(inProgress = true)
        openCodeGoJob = viewModelScope.launch {
            try {
                graph.openCodeGoRepository.connect(apiKey)
                _openCodeGoConnect.value = OpenCodeGoConnectUiState()
                onProviderConnected(Provider.OPENCODE_GO)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OpenCodeGoApiException) {
                _openCodeGoConnect.value = OpenCodeGoConnectUiState(
                    error = e.message ?: "Could not connect OpenCode Go.",
                )
            } catch (e: IOException) {
                _openCodeGoConnect.value = OpenCodeGoConnectUiState(
                    error = e.message ?: "Network error. Check your connection and try again.",
                )
            } catch (e: Exception) {
                _openCodeGoConnect.value = OpenCodeGoConnectUiState(
                    error = e.message ?: "Could not connect OpenCode Go.",
                )
            }
        }
    }

    fun cancelOpenCodeGoConnect() {
        openCodeGoJob?.cancel()
        openCodeGoJob = null
        _openCodeGoConnect.value = OpenCodeGoConnectUiState()
        _screen.value = Screen.HOME
    }

    private fun onProviderConnected(provider: Provider) {
        graph.settingsStore.setActiveProvider(provider)
        graph.usageRepository.clearError(provider)
        _screen.value = Screen.HOME
        UsageWidgetProvider.updateAll(getApplication<Application>())
        graph.syncScheduler.ensurePeriodicSync()
        graph.syncScheduler.enqueueImmediateSync()
        syncProviders(listOf(provider), reportActiveFailure = true)
    }

    fun disconnectProvider(provider: Provider) {
        when (provider) {
            Provider.CODEX -> {
                signInJob?.cancel()
                signInJob = null
                graph.authRepository.signOut()
            }
            Provider.OPENCODE_GO -> {
                openCodeGoJob?.cancel()
                openCodeGoJob = null
                graph.openCodeGoRepository.signOut()
            }
        }
        graph.usageRepository.clearProvider(provider)
        val remaining = graph.connectedProviders()
        if (remaining.isEmpty()) {
            graph.syncScheduler.cancelAll()
            _screen.value = Screen.HOME
        } else if (graph.settingsStore.activeProvider.value == provider) {
            graph.settingsStore.setActiveProvider(remaining.first())
        }
        _message.value = when (provider) {
            Provider.CODEX -> "Signed out of ChatGPT Codex"
            Provider.OPENCODE_GO -> "Removed OpenCode Go API key"
        }
    }

    fun updateSettings(settings: AppSettings) {
        graph.settingsStore.update(settings)
        graph.usageRepository.rescheduleAlarms()
        UsageWidgetProvider.updateAll(getApplication<Application>())
    }

    fun sendTestNotification() {
        val posted = graph.notifier.notifyTest()
        _message.value = if (posted) {
            "Test notification sent"
        } else {
            "Notifications are turned off. Allow them for Usage Reminder in system settings."
        }
    }

    fun onPermissionsMaybeChanged() {
        graph.usageRepository.rescheduleAlarms()
    }

    // ---- Manual updates (GitHub Releases) ----------------------------------------------------

    /** Checks GitHub for a newer published build. Only runs when the user taps the button. */
    fun checkForUpdates() {
        val current = _updateState.value
        if (current is UpdateUiState.Checking || current is UpdateUiState.Downloading) return
        updateJob?.cancel()
        pendingUpdate = null
        _updateState.value = UpdateUiState.Checking
        updateJob = viewModelScope.launch {
            try {
                val latest = graph.updateRepository.fetchLatestRelease()
                _updateState.value = when {
                    latest == null -> UpdateUiState.Failed(
                        "No published builds were found on GitHub yet. Try again after the next build finishes.",
                    )
                    latest.isNewerThan(BuildConfig.VERSION_CODE.toLong()) -> {
                        pendingUpdate = latest
                        UpdateUiState.Available(latest)
                    }
                    else -> UpdateUiState.UpToDate(latest.versionName)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateException) {
                _updateState.value = UpdateUiState.Failed(e.message ?: "Couldn't check for updates.")
            } catch (e: IOException) {
                _updateState.value = UpdateUiState.Failed(
                    "Couldn't reach GitHub. Check your connection and try again.",
                )
            } catch (e: Exception) {
                _updateState.value = UpdateUiState.Failed(e.message ?: "Couldn't check for updates.")
            }
        }
    }

    /** Downloads the available update APK and verifies it before offering installation. */
    fun downloadUpdate() {
        val info = pendingUpdate ?: return
        if (_updateState.value is UpdateUiState.Downloading) return
        _updateState.value = UpdateUiState.Downloading(info, null)
        updateJob = viewModelScope.launch {
            try {
                val file = graph.updateRepository.downloadUpdate(info) { progress ->
                    _updateState.value = UpdateUiState.Downloading(info, progress)
                }
                graph.updateRepository.verifyDownloadedUpdate(file, info)
                _updateState.value = UpdateUiState.ReadyToInstall(info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateException) {
                _updateState.value = UpdateUiState.Failed(
                    message = e.message ?: "Download failed.",
                    retryDownload = e.retryDownload,
                )
            } catch (e: IOException) {
                _updateState.value = UpdateUiState.Failed(
                    message = "Download failed. Check your connection and try again.",
                    retryDownload = true,
                )
            } catch (e: Exception) {
                _updateState.value = UpdateUiState.Failed(
                    message = e.message ?: "Download failed.",
                    retryDownload = true,
                )
            }
        }
    }

    /** Opens Android's installer, or the "install unknown apps" screen the first time. */
    fun installUpdate() {
        val app = getApplication<Application>()
        val file = graph.updateRepository.downloadedApkFile()
        when (ApkInstaller.install(app, file)) {
            InstallResult.Started -> Unit
            InstallResult.NeedsPermission -> {
                ApkInstaller.openInstallPermissionSettings(app)
                _message.value = "Allow installs for Usage Reminder, then tap Install update again."
            }
            InstallResult.Failed -> {
                _updateState.value = UpdateUiState.Failed(
                    message = "The update file is missing. Download it again.",
                    retryDownload = true,
                )
            }
        }
    }

    // ---- State assembly ----------------------------------------------------------------------

    private fun buildUiState(
        screen: Screen,
        accountFlows: AccountFlows,
        settings: AppSettings,
        activePreference: Provider,
        transient: TransientUiState,
    ): AppUiState {
        val accounts = buildAccounts(accountFlows.codex, accountFlows.openCodeGo, accountFlows.snapshots)
        val connected = Provider.entries.filter { it in accounts }
        val active = if (activePreference in accounts) activePreference else connected.firstOrNull() ?: Provider.CODEX
        val snapshot = accountFlows.snapshots[active] ?: UsageSnapshot()
        val welcomeError = if (connected.isEmpty()) {
            accountFlows.snapshots.values.mapNotNull { it.lastError }.firstOrNull()
        } else {
            null
        }
        return AppUiState(
            screen = screen,
            connectedProviders = connected,
            activeProvider = active,
            accounts = accounts,
            snapshot = snapshot,
            settings = settings,
            refreshing = transient.refreshing,
            signIn = transient.signIn,
            openCodeGoConnect = transient.openCodeGoConnect,
            message = transient.message,
            update = transient.update,
            welcomeError = welcomeError,
        )
    }

    private fun buildInitialUiState(): AppUiState = buildUiState(
        screen = Screen.HOME,
        accountFlows = AccountFlows(
            codex = graph.authRepository.currentCredential(),
            openCodeGo = graph.openCodeGoRepository.currentCredential(),
            snapshots = graph.usageRepository.snapshots.value,
        ),
        settings = graph.settingsStore.settings.value,
        activePreference = graph.settingsStore.activeProvider.value,
        transient = TransientUiState(
            refreshing = false,
            signIn = SignInUiState(),
            openCodeGoConnect = OpenCodeGoConnectUiState(),
            message = null,
            update = UpdateUiState.Idle,
        ),
    )

    private fun buildAccounts(
        codex: CodexCredential?,
        openCodeGo: OpenCodeGoCredential?,
        snapshots: Map<Provider, UsageSnapshot>,
    ): Map<Provider, ProviderAccount> {
        val result = LinkedHashMap<Provider, ProviderAccount>()
        if (codex != null) {
            val snapshot = snapshots[Provider.CODEX]
            result[Provider.CODEX] = ProviderAccount(
                provider = Provider.CODEX,
                identifier = snapshot?.email ?: codex.email?.takeIf { it.isNotBlank() } ?: "ChatGPT account",
                planLabel = Formatters.formatPlan(snapshot?.planType ?: codex.planType),
            )
        }
        if (openCodeGo != null) {
            result[Provider.OPENCODE_GO] = ProviderAccount(
                provider = Provider.OPENCODE_GO,
                identifier = "API key ${Formatters.maskApiKey(openCodeGo.apiKey)}",
                planLabel = null,
            )
        }
        return result
    }

    private companion object {
        const val MAX_POLLS = 120
        const val DEFAULT_CODE_LIFETIME_SECONDS = 900L
    }
}
