package com.vizzy.usagereminder.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vizzy.usagereminder.network.CodexOAuth
import com.vizzy.usagereminder.network.OpenCodeGo
import com.vizzy.usagereminder.ui.theme.AppColors

@Composable
fun AppRoot(viewModel: AppViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val showsSignIn = state.screen == Screen.SIGN_IN
    val showsClaudeSignIn = state.screen == Screen.CLAUDE_SIGN_IN
    val showsOpenCodeGoConnect = state.screen == Screen.OPENCODE_GO_KEY
    val showsAntigravityConnect = state.screen == Screen.ANTIGRAVITY_CONNECT
    val showsSettings = state.screen == Screen.SETTINGS && state.accounts.isNotEmpty()

    BackHandler(
        enabled = showsSignIn || showsClaudeSignIn || showsOpenCodeGoConnect ||
            showsAntigravityConnect || showsSettings,
    ) {
        when {
            showsSignIn -> viewModel.cancelSignIn()
            showsClaudeSignIn -> viewModel.cancelClaudeSignIn()
            showsOpenCodeGoConnect -> viewModel.cancelOpenCodeGoConnect()
            showsAntigravityConnect -> viewModel.cancelAntigravityConnect()
            showsSettings -> viewModel.navigate(Screen.HOME)
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }

    Box(modifier = Modifier.fillMaxSize().background(AppColors.Background)) {
        when {
            showsSignIn -> SignInScreen(
                state = state.signIn,
                onCancel = viewModel::cancelSignIn,
                onRetry = viewModel::retrySignIn,
                onOpenAuthPage = {
                    openUrl(context, CodexOAuth.DEVICE_VERIFY_URL) {
                        viewModel.showMessage("No browser found to open the sign-in page.")
                    }
                },
                onCopyCode = { code ->
                    copyToClipboard(context, "Codex sign-in code", code)
                    viewModel.showMessage("Code copied to clipboard")
                },
            )

            showsClaudeSignIn -> ClaudeSignInScreen(
                state = state.claudeSignIn,
                onCancel = viewModel::cancelClaudeSignIn,
                onRetry = viewModel::retryClaudeSignIn,
                onOpenAuthPage = {
                    val url = state.claudeSignIn.authUrl
                    if (url == null) {
                        viewModel.showMessage("Sign-in link isn't ready yet.")
                    } else {
                        openUrl(context, url) {
                            viewModel.showMessage("No browser found to open the sign-in page.")
                        }
                    }
                },
                onCopyAuthUrl = {
                    val url = state.claudeSignIn.authUrl
                    if (url != null) {
                        copyToClipboard(context, "Claude sign-in link", url)
                        viewModel.showMessage("Sign-in link copied to clipboard")
                    }
                },
                onSubmitInput = viewModel::submitClaudeAuthInput,
            )

            showsOpenCodeGoConnect -> OpenCodeGoConnectScreen(
                state = state.openCodeGoConnect,
                onCancel = viewModel::cancelOpenCodeGoConnect,
                onConnect = viewModel::connectOpenCodeGo,
                onOpenAuthPage = {
                    openUrl(context, OpenCodeGo.AUTH_URL) {
                        viewModel.showMessage("No browser found to open the OpenCode page.")
                    }
                },
            )

            showsAntigravityConnect -> AntigravityConnectScreen(
                state = state.antigravityConnect,
                onCancel = viewModel::cancelAntigravityConnect,
                onConnect = viewModel::connectAntigravity,
                onOpenUrl = { url ->
                    openUrl(context, url) {
                        viewModel.showMessage("No browser found to open that link.")
                    }
                },
                onOpenUsageReminderSettings = {
                    openAppDetailsSettings(context, context.packageName)
                },
                onOpenTermuxSettings = {
                    openAppDetailsSettings(context, "com.termux")
                },
                onOpenTermux = {
                    if (!openApp(context, "com.termux")) {
                        viewModel.showMessage("Install Termux first.")
                    }
                },
                onCopyCommand = { label, command ->
                    copyToClipboard(context, label, command)
                    viewModel.showMessage("Copied to clipboard")
                },
            )

            state.accounts.isEmpty() -> WelcomeScreen(
                error = state.welcomeError,
                onSignIn = viewModel::beginSignIn,
                onSignInClaude = viewModel::beginClaudeSignIn,
                onConnectOpenCodeGo = viewModel::beginOpenCodeGoConnect,
                onConnectAntigravity = viewModel::beginAntigravityConnect,
            )

            showsSettings -> SettingsScreen(
                state = state,
                onBack = { viewModel.navigate(Screen.HOME) },
                onUpdateSettings = viewModel::updateSettings,
                onTestNotification = viewModel::sendTestNotification,
                onCheckForUpdates = viewModel::checkForUpdates,
                onDownloadUpdate = viewModel::downloadUpdate,
                onInstallUpdate = viewModel::installUpdate,
                onSignInCodex = viewModel::beginSignIn,
                onSignInClaude = viewModel::beginClaudeSignIn,
                onConnectOpenCodeGo = viewModel::beginOpenCodeGoConnect,
                onConnectAntigravity = viewModel::beginAntigravityConnect,
                onDisconnectAccount = viewModel::disconnectAccount,
            )

            else -> HomeScreen(
                state = state,
                onRefresh = viewModel::refresh,
                onOpenSettings = { viewModel.navigate(Screen.SETTINGS) },
                onPermissionsMaybeChanged = viewModel::onPermissionsMaybeChanged,
                onSelectAccount = viewModel::selectAccount,
                onUpdateSettings = viewModel::updateSettings,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
            snackbar = { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = AppColors.CardElevated,
                    contentColor = AppColors.TextPrimary,
                    shape = RoundedCornerShape(12.dp),
                )
            },
        )
    }
}
