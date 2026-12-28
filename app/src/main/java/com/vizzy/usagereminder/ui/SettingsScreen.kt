package com.vizzy.usagereminder.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vizzy.usagereminder.BuildConfig
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountSummary
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.MINUTES_PER_DAY
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.RefreshInterval
import com.vizzy.usagereminder.ui.theme.AppColors
import com.vizzy.usagereminder.util.Formatters
import java.time.DayOfWeek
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
    onSignInClaude: () -> Unit,
    onConnectOpenCodeGo: () -> Unit,
    onConnectAntigravity: () -> Unit,
    onDisconnectAccount: (AccountId) -> Unit,
) {
    var pendingDisconnect by remember { mutableStateOf<AccountSummary?>(null) }
    val settings = state.settings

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
                    title = "Only when limit was hit",
                    subtitle = "Skip alerts for windows that reset below 100%",
                    checked = settings.onlyWhenLimitHit,
                    onCheckedChange = { onUpdateSettings(settings.copy(onlyWhenLimitHit = it)) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Turn each meter's reminder on or off from the Home screen. Scheduled reminders use the last saved reset times, even when you're offline.",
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
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                OptionPickerRow(
                    title = "Gauge style",
                    subtitle = "Show usage as a ring or a meter bar",
                    selectedLabel = when (settings.gaugeStyle) {
                        GaugeStyle.RING -> "Ring"
                        GaugeStyle.METER -> "Meter bar"
                    },
                    options = listOf(
                        "Ring" to { onUpdateSettings(settings.copy(gaugeStyle = GaugeStyle.RING)) },
                        "Meter bar" to { onUpdateSettings(settings.copy(gaugeStyle = GaugeStyle.METER)) },
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Home-screen widgets follow Inverse mode and choose their own gauge style when you set them up.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Usage refresh")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                OptionPickerRow(
                    title = "Refresh interval",
                    subtitle = "Longer intervals save battery",
                    selectedLabel = settings.refreshInterval.label,
                    options = RefreshInterval.entries.map { option ->
                        option.label to { onUpdateSettings(settings.copy(refreshInterval = option)) }
                    },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                ToggleRow(
                    title = "Wi-Fi only",
                    subtitle = "Require Wi-Fi even when you tap Refresh",
                    checked = settings.wifiOnly,
                    onCheckedChange = { onUpdateSettings(settings.copy(wifiOnly = it)) },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                ToggleRow(
                    title = "Pause on low battery",
                    subtitle = "Delay background refreshes to save power",
                    checked = settings.batteryNotLow,
                    onCheckedChange = { onUpdateSettings(settings.copy(batteryNotLow = it)) },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                ToggleRow(
                    title = "Only while charging",
                    subtitle = "Wait for a charger before refreshing in the background",
                    checked = settings.chargingOnly,
                    onCheckedChange = { onUpdateSettings(settings.copy(chargingOnly = it)) },
                )
            }
            Spacer(Modifier.height(8.dp))
            val updatedAt = state.snapshot.lastUpdatedAtMs
            Text(
                text = if (updatedAt != null) {
                    val time = DateUtils.formatDateTime(
                        LocalContext.current,
                        updatedAt,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
                    )
                    "Last updated $time"
                } else {
                    "Not synced yet"
                },
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(20.dp))
            SectionLabel("Notifications")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                ToggleRow(
                    title = "Quiet hours",
                    subtitle = quietHoursSubtitle(settings),
                    checked = settings.quietHoursEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(quietHoursEnabled = it)) },
                )
                if (settings.quietHoursEnabled) {
                    HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                    OptionPickerRow(
                        title = "From",
                        subtitle = "Notifications pause at this time",
                        selectedLabel = Formatters.formatClockTime(settings.quietHoursStartMinute),
                        options = QUIET_TIME_OPTIONS.map { minute ->
                            val label = Formatters.formatClockTime(minute)
                            label to {
                                onUpdateSettings(settings.copy(quietHoursStartMinute = minute))
                            }
                        },
                    )
                    HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                    OptionPickerRow(
                        title = "To",
                        subtitle = "Notifications resume at this time",
                        selectedLabel = Formatters.formatClockTime(settings.quietHoursEndMinute),
                        options = QUIET_TIME_OPTIONS.map { minute ->
                            val label = Formatters.formatClockTime(minute)
                            label to {
                                onUpdateSettings(settings.copy(quietHoursEndMinute = minute))
                            }
                        },
                    )
                }
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                DaysOffRow(
                    selectedDays = settings.notificationOffDays,
                    onDaysChange = { onUpdateSettings(settings.copy(notificationOffDays = it)) },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                ActionRow(
                    title = "Send a test notification",
                    subtitle = "Check that alerts reach your phone",
                    actionLabel = "Send",
                    onClick = onTestNotification,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Reset alerts during quiet hours or on days off are skipped, not sent later. Test notifications still send.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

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
            SectionLabel("Accounts")
            Spacer(Modifier.height(8.dp))
            state.accounts.forEach { account ->
                val provider = account.provider
                AppCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = provider.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = AppColors.TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = account.accountLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton(
                        text = providerDisconnectButton(provider),
                        onClick = { pendingDisconnect = account },
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = AppColors.Danger,
                        borderColor = AppColors.Danger.copy(alpha = 0.4f),
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            Provider.entries.forEach { provider ->
                val hasExisting = state.accounts.any { it.provider == provider }
                AppCard(contentPadding = PaddingValues(0.dp)) {
                    ActionRow(
                        title = providerAddTitle(provider, hasExisting),
                        subtitle = providerAddSubtitle(provider, hasExisting),
                        actionLabel = providerActionLabel(provider),
                        onClick = {
                            when (provider) {
                                Provider.CODEX -> onSignInCodex()
                                Provider.CLAUDE -> onSignInClaude()
                                Provider.OPENCODE_GO -> onConnectOpenCodeGo()
                                Provider.ANTIGRAVITY -> onConnectAntigravity()
                            }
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
        val provider = removing.provider
        AlertDialog(
            onDismissRequest = { pendingDisconnect = null },
            containerColor = AppColors.CardElevated,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = { Text(providerDisconnectTitle(provider)) },
            text = { Text(providerDisconnectMessage(provider, removing.identifier)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDisconnect = null
                        onDisconnectAccount(removing.id)
                    },
                ) {
                    Text(
                        providerDisconnectConfirm(provider),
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

private fun providerAddTitle(provider: Provider, hasExisting: Boolean): String = when (provider) {
    Provider.CODEX -> if (hasExisting) "Add another ChatGPT account" else "Sign in with ChatGPT"
    Provider.CLAUDE -> if (hasExisting) "Add another Claude account" else "Sign in with Claude"
    Provider.OPENCODE_GO -> if (hasExisting) "Add another OpenCode Go account" else "Connect OpenCode Go"
    Provider.ANTIGRAVITY ->
        if (hasExisting) "Reconnect Google Antigravity" else "Connect Google Antigravity"
}

private fun providerAddSubtitle(provider: Provider, hasExisting: Boolean): String = when (provider) {
    Provider.CODEX -> if (hasExisting) "Connect another ChatGPT Codex account" else "Add a ChatGPT Codex account"
    Provider.CLAUDE -> if (hasExisting) "Connect another Claude Pro or Max account" else "Add a Claude Pro or Max account"
    Provider.OPENCODE_GO -> if (hasExisting) "Add another OpenCode Go API key" else "Add an OpenCode Go API key"
    Provider.ANTIGRAVITY ->
        if (hasExisting) "Re-run the Termux setup or switch Google account" else "Set up Termux and the official Antigravity CLI"
}

private val QUIET_TIME_OPTIONS: List<Int> = (0 until MINUTES_PER_DAY step 30).toList()

private val WEEK_DAYS: List<DayOfWeek> = listOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
    DayOfWeek.SATURDAY,
    DayOfWeek.SUNDAY,
)

private fun quietHoursSubtitle(settings: AppSettings): String {
    if (!settings.quietHoursEnabled) return "Pause notifications during a set window"
    if (settings.quietHoursStartMinute == settings.quietHoursEndMinute) return "No notifications all day"
    val start = Formatters.formatClockTime(settings.quietHoursStartMinute)
    val end = Formatters.formatClockTime(settings.quietHoursEndMinute)
    return "No notifications from $start to $end"
}

private fun dayShortLabel(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Mo"
    DayOfWeek.TUESDAY -> "Tu"
    DayOfWeek.WEDNESDAY -> "We"
    DayOfWeek.THURSDAY -> "Th"
    DayOfWeek.FRIDAY -> "Fr"
    DayOfWeek.SATURDAY -> "Sa"
    DayOfWeek.SUNDAY -> "Su"
}

private fun dayFullLabel(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Monday"
    DayOfWeek.TUESDAY -> "Tuesday"
    DayOfWeek.WEDNESDAY -> "Wednesday"
    DayOfWeek.THURSDAY -> "Thursday"
    DayOfWeek.FRIDAY -> "Friday"
    DayOfWeek.SATURDAY -> "Saturday"
    DayOfWeek.SUNDAY -> "Sunday"
}

private fun providerActionLabel(provider: Provider): String = when (provider) {
    Provider.OPENCODE_GO, Provider.ANTIGRAVITY -> "Connect"
    else -> "Sign in"
}

private fun providerDisconnectButton(provider: Provider): String = when (provider) {
    Provider.OPENCODE_GO -> "Remove API key"
    Provider.ANTIGRAVITY -> "Disconnect"
    else -> "Sign out"
}

private fun providerDisconnectTitle(provider: Provider): String = when (provider) {
    Provider.CODEX -> "Sign out of ChatGPT Codex?"
    Provider.CLAUDE -> "Sign out of Claude?"
    Provider.OPENCODE_GO -> "Remove OpenCode Go API key?"
    Provider.ANTIGRAVITY -> "Disconnect Google Antigravity?"
}

private fun providerDisconnectMessage(provider: Provider, identifier: String): String = when (provider) {
    Provider.CODEX ->
        "Usage Reminder will stop tracking ChatGPT Codex usage for $identifier and cancel its scheduled reminders until you sign in again."
    Provider.CLAUDE ->
        "Usage Reminder will stop tracking Claude usage for $identifier and cancel its scheduled reminders until you sign in again."
    Provider.OPENCODE_GO ->
        "Usage Reminder will stop tracking OpenCode Go usage for $identifier and cancel its scheduled reminders until you add a key again."
    Provider.ANTIGRAVITY ->
        "Usage Reminder will stop tracking Google Antigravity usage for $identifier and cancel its scheduled reminders. To sign out of Google in Termux, run `agy logout` there."
}

private fun providerDisconnectConfirm(provider: Provider): String = when (provider) {
    Provider.OPENCODE_GO -> "Remove"
    Provider.ANTIGRAVITY -> "Disconnect"
    else -> "Sign out"
}

@Composable
private fun OptionPickerRow(
    title: String,
    subtitle: String,
    selectedLabel: String,
    options: List<Pair<String, () -> Unit>>,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = selectedLabel,
                style = MaterialTheme.typography.labelLarge,
                color = AppColors.Accent,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = AppColors.TextSecondary,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = AppColors.CardElevated,
        ) {
            options.forEach { (label, onSelect) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.TextPrimary,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect()
                    },
                )
            }
        }
    }
}

@Composable
private fun DaysOffRow(
    selectedDays: Set<DayOfWeek>,
    onDaysChange: (Set<DayOfWeek>) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Days off", style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
        Spacer(Modifier.height(2.dp))
        Text(
            "No notifications on selected days",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WEEK_DAYS.forEach { day ->
                val selected = day in selectedDays
                val shape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(shape)
                        .background(if (selected) AppColors.Accent else AppColors.Track)
                        .toggleable(
                            value = selected,
                            role = Role.Checkbox,
                            onValueChange = { checked ->
                                onDaysChange(if (checked) selectedDays + day else selectedDays - day)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = dayShortLabel(day),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) AppColors.OnAccent else AppColors.TextSecondary,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.clearAndSetSemantics {
                            contentDescription = dayFullLabel(day)
                        },
                    )
                }
            }
        }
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
