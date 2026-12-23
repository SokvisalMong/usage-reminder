package com.vizzy.usagereminder.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.BuildConfig
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.AccountSummary
import com.vizzy.usagereminder.data.AntigravityCredential
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.ClaudeCredential
import com.vizzy.usagereminder.data.CodexCredential
import com.vizzy.usagereminder.data.OpenCodeGoCredential
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.sortedForDisplay
import com.vizzy.usagereminder.data.toSummary
import com.vizzy.usagereminder.network.ClaudeApiException
import com.vizzy.usagereminder.network.ClaudeOAuthFlow
import com.vizzy.usagereminder.network.CodexApiException
import com.vizzy.usagereminder.network.DeviceCode
import com.vizzy.usagereminder.network.DevicePollResult
import com.vizzy.usagereminder.repository.AntigravityConnectionException
import com.vizzy.usagereminder.repository.OpenCodeGoApiException
import com.vizzy.usagereminder.repository.SessionExpiredException
import com.vizzy.usagereminder.repository.SyncOutcome
import com.vizzy.usagereminder.update.ApkInstaller
import com.vizzy.usagereminder.update.InstallResult
import com.vizzy.usagereminder.update.UpdateException
import com.vizzy.usagereminder.update.UpdateInfo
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

enum class Screen { HOME, SIGN_IN, SETTINGS, OPENCODE_GO_KEY, CLAUDE_SIGN_IN, ANTIGRAVITY_CONNECT }

data class SignInUiState(
    val inProgress: Boolean = false,
    val deviceCode: DeviceCode? = null,
    val error: String? = null,
)

data class OpenCodeGoConnectUiState(
    val inProgress: Boolean = false,
    val error: String? = null,
)

data class AntigravityConnectUiState(
    val inProgress: Boolean = false,
    val error: String? = null,
)

data class ClaudeSignInUiState(
    val starting: Boolean = false,
    val authUrl: String? = null,
    val completing: Boolean = false,
    val error: String? = null,
    val inputError: String? = null,
)

data class AppUiState(
    val screen: Screen = Screen.HOME,
    val accounts: List<AccountSummary> = emptyList(),
    val activeAccountId: AccountId? = null,
    val activeProvider: Provider = Provider.CODEX,
    val snapshot: UsageSnapshot = UsageSnapshot(),
    val settings: AppSettings = AppSettings(),
    val refreshing: Boolean = false,
    val signIn: SignInUiState = SignInUiState(),
    val openCodeGoConnect: OpenCodeGoConnectUiState = OpenCodeGoConnectUiState(),
    val claudeSignIn: ClaudeSignInUiState = ClaudeSignInUiState(),
    val antigravityConnect: AntigravityConnectUiState = AntigravityConnectUiState(),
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
    val codex: Map<AccountId, CodexCredential>,
    val openCodeGo: Map<AccountId, OpenCodeGoCredential>,
    val claude: Map<AccountId, ClaudeCredential>,
    val antigravity: Map<AccountId, AntigravityCredential>,
    val snapshots: Map<AccountId, UsageSnapshot>,
)

private data class SignInFlows(
    val signIn: SignInUiState,
    val openCodeGoConnect: OpenCodeGoConnectUiState,
    val claudeSignIn: ClaudeSignInUiState,
    val antigravityConnect: AntigravityConnectUiState,
)

private data class TransientUiState(
    val refreshing: Boolean,
    val signIn: SignInUiState,
    val openCodeGoConnect: OpenCodeGoConnectUiState,
    val claudeSignIn: ClaudeSignInUiState,
    val antigravityConnect: AntigravityConnectUiState,
    val message: String?,
    val update: UpdateUiState,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = AppGraph

    private val _screen = MutableStateFlow(Screen.HOME)
    private val _refreshing = MutableStateFlow(false)
    private val _signIn = MutableStateFlow(SignInUiState())
    private val _openCodeGoConnect = MutableStateFlow(OpenCodeGoConnectUiState())
    private val _claudeSignIn = MutableStateFlow(ClaudeSignInUiState())
    private val _antigravityConnect = MutableStateFlow(AntigravityConnectUiState())
    private val _message = MutableStateFlow<String?>(null)
    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)

    private var signInJob: Job? = null
    private var openCodeGoJob: Job? = null
    private var claudeSignInJob: Job? = null
    private var antigravityConnectJob: Job? = null
    private var claudeFlow: ClaudeOAuthFlow? = null
    private var updateJob: Job? = null
    private var pendingUpdate: UpdateInfo? = null

    private val accountFlows = combine(
        graph.authRepository.credentials,
        graph.openCodeGoRepository.credentials,
        graph.claudeAuthRepository.credentials,
        graph.antigravityRepository.credentials,
        graph.usageRepository.snapshots,
    ) { codex, openCodeGo, claude, antigravity, snapshots ->
        AccountFlows(codex, openCodeGo, claude, antigravity, snapshots)
    }

    private val signInFlows = combine(
        _signIn,
        _openCodeGoConnect,
        _claudeSignIn,
        _antigravityConnect,
    ) { signIn, openCodeGoConnect, claudeSignIn, antigravityConnect ->
        SignInFlows(signIn, openCodeGoConnect, claudeSignIn, antigravityConnect)
    }

    private val baseTransientState = combine(
        _refreshing,
        _message,
        signInFlows,
    ) { refreshing, message, signIns ->
        TransientUiState(
            refreshing = refreshing,
            signIn = signIns.signIn,
            openCodeGoConnect = signIns.openCodeGoConnect,
            claudeSignIn = signIns.claudeSignIn,
            antigravityConnect = signIns.antigravityConnect,
            message = message,
            update = UpdateUiState.Idle,
        )
    }

    private val transientState = combine(baseTransientState, _updateState) { state, update ->
        state.copy(update = update)
    }

    val uiState: StateFlow<AppUiState> = combine(
        _screen,
        accountFlows,
        graph.settingsStore.settings,
        graph.settingsStore.activeAccount,
        transientState,
    ) { screen, accounts, settings, activePreference, transient ->
        buildUiState(screen, accounts, settings, activePreference, transient)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildInitialUiState(),
    )

    init {
        val connected = graph.connectedAccounts()
        if (connected.isNotEmpty()) {
            graph.syncScheduler.ensurePeriodicSync(graph.settingsStore.settings.value.refreshInterval)
            syncAccounts(connected, reportActiveFailure = false)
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

    fun selectAccount(accountId: AccountId) {
        if (graph.connectedAccounts().any { it.id == accountId }) {
            graph.settingsStore.setActiveAccount(accountId)
        }
    }

    fun refresh() {
        val active = currentActiveAccount() ?: return
        syncAccounts(listOf(active), reportActiveFailure = true)
    }

    private fun currentActiveAccount(): AccountRef? {
        val connected = graph.connectedAccounts()
        val preferred = graph.settingsStore.activeAccount.value
        return connected.firstOrNull { it.id == preferred } ?: connected.firstOrNull()
    }

    private fun syncAccounts(accounts: List<AccountRef>, reportActiveFailure: Boolean) {
        if (accounts.isEmpty()) return
        viewModelScope.launch {
            _refreshing.value = true
            try {
                var failure: Pair<AccountId, String>? = null
                for (account in accounts) {
                    when (val outcome = graph.usageRepository.syncAccount(account, notifyResets = false)) {
                        is SyncOutcome.Failure -> failure = account.id to outcome.message
                        SyncOutcome.Success, SyncOutcome.SignedOut -> Unit
                    }
                }
                val activeFailure = failure?.takeIf { it.first == currentActiveAccount()?.id }
                if (reportActiveFailure && activeFailure != null) {
                    _message.value = activeFailure.second
                }
            } finally {
                _refreshing.value = false
            }
        }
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
                            val credential = graph.authRepository.completeSignIn(result.authorizationCode, result.codeVerifier)
                            onAccountConnected(credential.id)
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
                val credential = graph.openCodeGoRepository.connect(apiKey)
                _openCodeGoConnect.value = OpenCodeGoConnectUiState()
                onAccountConnected(credential.id)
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

    // ---- Google Antigravity (Termux CLI) ------------------------------------------------------

    fun beginAntigravityConnect() {
        antigravityConnectJob?.cancel()
        antigravityConnectJob = null
        _antigravityConnect.value = AntigravityConnectUiState()
        _screen.value = Screen.ANTIGRAVITY_CONNECT
    }

    fun connectAntigravity() {
        if (_antigravityConnect.value.inProgress) return
        antigravityConnectJob?.cancel()
        _antigravityConnect.value = AntigravityConnectUiState(inProgress = true)
        antigravityConnectJob = viewModelScope.launch {
            try {
                val credential = graph.antigravityRepository.connect()
                _antigravityConnect.value = AntigravityConnectUiState()
                onAccountConnected(credential.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AntigravityConnectionException) {
                _antigravityConnect.value = AntigravityConnectUiState(
                    error = e.message ?: "Could not connect Google Antigravity.",
                )
            } catch (e: Exception) {
                _antigravityConnect.value = AntigravityConnectUiState(
                    error = e.message ?: "Could not connect Google Antigravity.",
                )
            }
        }
    }

    fun cancelAntigravityConnect() {
        antigravityConnectJob?.cancel()
        antigravityConnectJob = null
        _antigravityConnect.value = AntigravityConnectUiState()
        _screen.value = Screen.HOME
    }

    // ---- Claude sign-in (OAuth authorization code + PKCE) ------------------------------------

    fun beginClaudeSignIn() {
        claudeSignInJob?.cancel()
        claudeFlow?.cancel()
        claudeSignInJob = null
        claudeFlow = null
        _claudeSignIn.value = ClaudeSignInUiState(starting = true)
        _screen.value = Screen.CLAUDE_SIGN_IN
        claudeSignInJob = viewModelScope.launch {
            var flow: ClaudeOAuthFlow? = null
            try {
                val started = graph.claudeAuthRepository.beginSignIn()
                flow = started
                claudeFlow = started
                _claudeSignIn.value = ClaudeSignInUiState(authUrl = started.authUrl)
                val code = started.awaitCode()
                _claudeSignIn.value = _claudeSignIn.value.copy(completing = true, inputError = null)
                val credential = graph.claudeAuthRepository.completeSignIn(started, code)
                if (claudeFlow === started) claudeFlow = null
                onAccountConnected(credential.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ClaudeApiException) {
                failClaudeSignIn(e.message ?: "Sign-in failed. Please try again.")
            } catch (e: SessionExpiredException) {
                failClaudeSignIn(e.message ?: "Sign-in failed. Please try again.")
            } catch (e: IOException) {
                failClaudeSignIn(e.message ?: "Network error during sign-in. Please try again.")
            } catch (e: Exception) {
                failClaudeSignIn(e.message ?: "Sign-in failed. Please try again.")
            } finally {
                flow?.cancel()
                if (flow != null && claudeFlow === flow) claudeFlow = null
            }
        }
    }

    private fun failClaudeSignIn(message: String) {
        _claudeSignIn.value = _claudeSignIn.value.copy(
            starting = false,
            completing = false,
            error = message,
        )
    }

    fun retryClaudeSignIn() = beginClaudeSignIn()

    /** Feeds a pasted redirect URL or code into the waiting [ClaudeOAuthFlow]. */
    fun submitClaudeAuthInput(input: String) {
        val flow = claudeFlow ?: return
        val rejection = flow.submitManualInput(input)
        if (rejection != null) {
            _claudeSignIn.value = _claudeSignIn.value.copy(inputError = rejection)
        } else {
            _claudeSignIn.value = _claudeSignIn.value.copy(inputError = null, completing = true)
        }
    }

    fun cancelClaudeSignIn() {
        claudeSignInJob?.cancel()
        claudeSignInJob = null
        claudeFlow?.cancel()
        claudeFlow = null
        _claudeSignIn.value = ClaudeSignInUiState()
        _screen.value = Screen.HOME
    }

    private fun onAccountConnected(accountId: AccountId) {
        val account = graph.connectedAccounts().firstOrNull { it.id == accountId }
        graph.settingsStore.setActiveAccount(accountId)
        graph.usageRepository.clearError(accountId)
        _screen.value = Screen.HOME
        UsageWidgetProvider.updateAll(getApplication<Application>())
        graph.syncScheduler.ensurePeriodicSync(graph.settingsStore.settings.value.refreshInterval)
        graph.syncScheduler.enqueueImmediateSync()
        if (account != null) syncAccounts(listOf(account), reportActiveFailure = true)
    }

    fun disconnectAccount(accountId: AccountId) {
        val account = graph.connectedAccounts().firstOrNull { it.id == accountId } ?: return
        when (account.provider) {
            Provider.CODEX -> graph.authRepository.signOut(accountId)
            Provider.OPENCODE_GO -> graph.openCodeGoRepository.signOut(accountId)
            Provider.CLAUDE -> graph.claudeAuthRepository.signOut(accountId)
            Provider.ANTIGRAVITY -> graph.antigravityRepository.disconnect(accountId)
        }
        graph.usageRepository.clearAccount(accountId, account.provider)
        graph.settingsStore.clearAccount(accountId)
        val remaining = graph.connectedAccounts()
        if (remaining.isEmpty()) {
            graph.syncScheduler.cancelAll()
            _screen.value = Screen.HOME
        } else {
            val preferred = graph.settingsStore.activeAccount.value
            if (preferred == null || remaining.none { it.id == preferred }) {
                graph.settingsStore.setActiveAccount(remaining.first().id)
            }
        }
        UsageWidgetProvider.updateAll(getApplication<Application>())
        _message.value = when (account.provider) {
            Provider.CODEX -> "Signed out of ChatGPT Codex"
            Provider.OPENCODE_GO -> "Removed OpenCode Go API key"
            Provider.CLAUDE -> "Signed out of Claude"
            Provider.ANTIGRAVITY -> "Disconnected Google Antigravity"
        }
    }

    fun updateSettings(settings: AppSettings) {
        val previous = graph.settingsStore.settings.value
        graph.settingsStore.update(settings)
        if (settings.refreshInterval != previous.refreshInterval && graph.connectedAccounts().isNotEmpty()) {
            graph.syncScheduler.ensurePeriodicSync(settings.refreshInterval)
        }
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
        activePreference: AccountId?,
        transient: TransientUiState,
    ): AppUiState {
        val accounts = buildAccounts(
            accountFlows.codex,
            accountFlows.openCodeGo,
            accountFlows.claude,
            accountFlows.antigravity,
            accountFlows.snapshots,
        )
        val active = accounts.firstOrNull { it.id == activePreference } ?: accounts.firstOrNull()
        val snapshot = active?.let { accountFlows.snapshots[it.id] } ?: UsageSnapshot()
        val welcomeError = if (accounts.isEmpty()) {
            accountFlows.snapshots.values.mapNotNull { it.lastError }.firstOrNull()
        } else {
            null
        }
        return AppUiState(
            screen = screen,
            accounts = accounts,
            activeAccountId = active?.id,
            activeProvider = active?.provider ?: Provider.CODEX,
            snapshot = snapshot,
            settings = settings,
            refreshing = transient.refreshing,
            signIn = transient.signIn,
            openCodeGoConnect = transient.openCodeGoConnect,
            claudeSignIn = transient.claudeSignIn,
            antigravityConnect = transient.antigravityConnect,
            message = transient.message,
            update = transient.update,
            welcomeError = welcomeError,
        )
    }

    private fun buildInitialUiState(): AppUiState = buildUiState(
        screen = Screen.HOME,
        accountFlows = AccountFlows(
            codex = graph.authRepository.credentials.value,
            openCodeGo = graph.openCodeGoRepository.credentials.value,
            claude = graph.claudeAuthRepository.credentials.value,
            antigravity = graph.antigravityRepository.credentials.value,
            snapshots = graph.usageRepository.snapshots.value,
        ),
        settings = graph.settingsStore.settings.value,
        activePreference = graph.settingsStore.activeAccount.value,
        transient = TransientUiState(
            refreshing = false,
            signIn = SignInUiState(),
            openCodeGoConnect = OpenCodeGoConnectUiState(),
            claudeSignIn = ClaudeSignInUiState(),
            antigravityConnect = AntigravityConnectUiState(),
            message = null,
            update = UpdateUiState.Idle,
        ),
    )

    private fun buildAccounts(
        codex: Map<AccountId, CodexCredential>,
        openCodeGo: Map<AccountId, OpenCodeGoCredential>,
        claude: Map<AccountId, ClaudeCredential>,
        antigravity: Map<AccountId, AntigravityCredential>,
        snapshots: Map<AccountId, UsageSnapshot>,
    ): List<AccountSummary> =
        (codex.values.map { it.toSummary(snapshots[it.id]) } +
            openCodeGo.values.map { it.toSummary(snapshots[it.id]) } +
            claude.values.map { it.toSummary(snapshots[it.id]) } +
            antigravity.values.map { it.toSummary(snapshots[it.id]) })
            .sortedForDisplay()

    private companion object {
        const val MAX_POLLS = 120
        const val DEFAULT_CODE_LIFETIME_SECONDS = 900L
    }
}
