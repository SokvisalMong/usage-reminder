package com.vizzy.usagereminder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vizzy.usagereminder.BuildConfig
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.ui.theme.AppColors
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onTestNotification: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onSignInCodex: () -> Unit,
    onConnectOpenCodeGo: () -> Unit,
    onDisconnectProvider: (Provider) -> Unit,
) {
    var pendingDisconnect by remember { mutableStateOf<Provider?>(null) }
    val settings = state.settings
    val supportsMonthly = state.connectedProviders.any { WindowKind.MONTHLY in it.windows }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = AppColors.TextPrimary,
                )
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.TextPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            SectionLabel("Reminders")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                ToggleRow(
                    title = "5-hour limit",
                    subtitle = "Alert when the 5-hour window resets",
                    checked = settings.notifyFiveHour,
                    onCheckedChange = { onUpdateSettings(settings.copy(notifyFiveHour = it)) },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                ToggleRow(
                    title = "Weekly limit",
                    subtitle = "Alert when the weekly window resets",
                    checked = settings.notifyWeekly,
                    onCheckedChange = { onUpdateSettings(settings.copy(notifyWeekly = it)) },
                )
                if (supportsMonthly) {
                    HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleRow(
                        title = "Monthly limit",
                        subtitle = "Alert when the monthly window resets",
                        checked = settings.notifyMonthly,
                        onCheckedChange = { onUpdateSettings(settings.copy(notifyMonthly = it)) },
                    )
                }
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                ToggleRow(
                    title = "Only when limit was hit",
                    subtitle = "Skip alerts for windows that reset below 100%",
                    checked = settings.onlyWhenLimitHit,
                    onCheckedChange = { onUpdateSettings(settings.copy(onlyWhenLimitHit = it)) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Checks every 15 minutes and sets an alarm for each reset time, even when the app is closed.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Display")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                ToggleRow(
                    title = "Inverse mode",
                    subtitle = "Show free usage instead of used",
                    checked = settings.inverseUsage,
                    onCheckedChange = { onUpdateSettings(settings.copy(inverseUsage = it)) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Home-screen widgets follow this setting.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Notifications")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                ActionRow(
                    title = "Send a test notification",
                    subtitle = "Check that alerts reach your phone",
                    actionLabel = "Send",
                    onClick = onTestNotification,
                )
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel("Updates")
            Spacer(Modifier.height(8.dp))
            UpdatesCard(
                state = state.update,
                onCheck = onCheckForUpdates,
                onDownload = onDownloadUpdate,
                onInstall = onInstallUpdate,
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Providers")
            Spacer(Modifier.height(8.dp))
            state.connectedProviders.forEach { provider ->
                val account = state.accounts[provider]
                AppCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = provider.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = AppColors.TextPrimary,
                    )
                    if (account != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = listOfNotNull(account.planLabel, account.identifier).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton(
                        text = if (provider == Provider.CODEX) "Sign out" else "Remove API key",
                        onClick = { pendingDisconnect = provider },
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = AppColors.Danger,
                        borderColor = AppColors.Danger.copy(alpha = 0.4f),
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            Provider.entries.filter { it !in state.connectedProviders }.forEach { provider ->
                AppCard(contentPadding = PaddingValues(0.dp)) {
                    ActionRow(
                        title = if (provider == Provider.CODEX) "Sign in with ChatGPT" else "Connect OpenCode Go",
                        subtitle = if (provider == Provider.CODEX) {
                            "Add a ChatGPT Codex account"
                        } else {
                            "Add an OpenCode Go API key"
                        },
                        actionLabel = if (provider == Provider.CODEX) "Sign in" else "Connect",
                        onClick = {
                            if (provider == Provider.CODEX) onSignInCodex() else onConnectOpenCodeGo()
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    val removing = pendingDisconnect
    if (removing != null) {
        AlertDialog(
            onDismissRequest = { pendingDisconnect = null },
            containerColor = AppColors.CardElevated,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = {
                Text(
                    if (removing == Provider.CODEX) {
                        "Sign out of ChatGPT Codex?"
                    } else {
                        "Remove OpenCode Go API key?"
                    },
                )
            },
            text = {
                Text(
                    if (removing == Provider.CODEX) {
                        "Usage Reminder will stop tracking ChatGPT Codex usage and cancel its scheduled reminders until you sign in again."
                    } else {
                        "Usage Reminder will stop tracking OpenCode Go usage and cancel its scheduled reminders until you add a key again."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDisconnect = null
                        onDisconnectProvider(removing)
                    },
                ) {
                    Text(
                        if (removing == Provider.CODEX) "Sign out" else "Remove",
                        color = AppColors.Danger,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDisconnect = null }) {
                    Text("Cancel", color = AppColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AppColors.OnAccent,
                checkedTrackColor = AppColors.Accent,
                checkedBorderColor = AppColors.Accent,
                uncheckedThumbColor = AppColors.TextSecondary,
                uncheckedTrackColor = AppColors.Track,
                uncheckedBorderColor = AppColors.BorderStrong,
            ),
        )
    }
}

@Composable
private fun UpdatesCard(
    state: UpdateUiState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    val currentVersion = BuildConfig.VERSION_NAME
    val currentCode = BuildConfig.VERSION_CODE

    AppCard(contentPadding = PaddingValues(0.dp)) {
        when (state) {
            UpdateUiState.Idle -> ActionRow(
                title = "Check for updates",
                subtitle = "Version $currentVersion (build $currentCode) · checks GitHub when you tap",
                actionLabel = "Check",
                onClick = onCheck,
            )

            UpdateUiState.Checking -> UpdateStatusRow(
                title = "Checking for updates…",
                subtitle = "Looking for the latest build on GitHub",
                trailing = {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = AppColors.Accent,
                    )
                },
            )

            is UpdateUiState.UpToDate -> Column {
                UpdateStatusRow(
                    title = "You're up to date",
                    subtitle = "Version $currentVersion (build $currentCode) is the newest published build",
                )
                UpdateActionArea {
                    SecondaryButton(
                        text = "Check again",
                        onClick = onCheck,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.Rounded.Refresh,
                    )
                }
            }

            is UpdateUiState.Available -> Column {
                UpdateStatusRow(
                    title = "Update available",
                    subtitle = "Version ${state.info.versionName} (build ${state.info.versionCode}) is ready to download. You have $currentVersion (build $currentCode).",
                )
                UpdateActionArea {
                    PrimaryButton(
                        text = "Download update",
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.Rounded.Download,
                    )
                }
            }

            is UpdateUiState.Downloading -> Column {
                val progress = state.progress
                UpdateStatusRow(
                    title = "Downloading update…",
                    subtitle = if (progress != null) {
                        "Version ${state.info.versionName} · ${(progress * 100).roundToInt()}%"
                    } else {
                        "Version ${state.info.versionName}"
                    },
                )
                UpdateActionArea {
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = AppColors.Accent,
                            trackColor = AppColors.Track,
                            strokeCap = StrokeCap.Round,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = AppColors.Accent,
                            trackColor = AppColors.Track,
                            strokeCap = StrokeCap.Round,
                        )
                    }
                }
            }

            is UpdateUiState.ReadyToInstall -> Column {
                UpdateStatusRow(
                    title = "Update ready to install",
                    subtitle = "Version ${state.info.versionName} (build ${state.info.versionCode}) is downloaded. Tap install and confirm the Android prompt.",
                )
                UpdateActionArea {
                    PrimaryButton(
                        text = "Install update",
                        onClick = onInstall,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.Rounded.SystemUpdate,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "The first time, Android will ask you to allow installs from Usage Reminder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextTertiary,
                    )
                }
            }

            is UpdateUiState.Failed -> Column {
                UpdateStatusRow(
                    title = if (state.retryDownload) "Download failed" else "Couldn't check for updates",
                    subtitle = state.message,
                )
                UpdateActionArea {
                    SecondaryButton(
                        text = if (state.retryDownload) "Try again" else "Check again",
                        onClick = if (state.retryDownload) onDownload else onCheck,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.Rounded.Refresh,
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateStatusRow(
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

@Composable
private fun UpdateActionArea(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        content = { content() },
    )
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onClick) {
            Text(actionLabel, style = MaterialTheme.typography.labelLarge)
        }
    }
}
