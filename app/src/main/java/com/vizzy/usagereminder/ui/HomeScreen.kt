package com.vizzy.usagereminder.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountSummary
import com.vizzy.usagereminder.data.AppSettings
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.ui.theme.AppColors
import com.vizzy.usagereminder.util.Formatters
import kotlinx.coroutines.delay

private const val KEY_NOTIFICATION_ASKED = "notification_permission_asked"

@Composable
fun HomeScreen(
    state: AppUiState,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onPermissionsMaybeChanged: () -> Unit,
    onSelectAccount: (AccountId) -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permissionTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationsGranted = remember(permissionTick) { areNotificationsEnabled(context) }
    val exactAlarmsGranted = remember(permissionTick) { canScheduleExactAlarms(context) }
    LaunchedEffect(permissionTick) {
        if (permissionTick > 0) onPermissionsMaybeChanged()
    }

    val permissionPrefs = remember { context.getSharedPreferences("ui_state", Context.MODE_PRIVATE) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissionTick++ }

    val onEnableNotifications: () -> Unit = {
        val needsRuntimePermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsRuntimePermission && !permissionPrefs.getBoolean(KEY_NOTIFICATION_ASKED, false)) {
            permissionPrefs.edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings(context)
        }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val account = state.accounts.firstOrNull { it.id == state.activeAccountId } ?: state.accounts.firstOrNull()
    val provider = account?.provider ?: state.activeProvider
    val snapshot = state.snapshot

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Usage",
                style = MaterialTheme.typography.headlineMedium,
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRefresh, enabled = !state.refreshing) {
                if (state.refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AppColors.Accent,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh usage",
                        tint = AppColors.TextPrimary,
                    )
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = AppColors.TextPrimary,
                )
            }
        }

        if (state.accounts.size > 1) {
            Spacer(Modifier.height(10.dp))
            AccountTabs(
                accounts = state.accounts,
                activeId = account?.id,
                onSelect = onSelectAccount,
            )
        }

        val error = snapshot.lastError
        if (error != null) {
            Spacer(Modifier.height(14.dp))
            BannerCard(
                icon = Icons.Rounded.ErrorOutline,
                tint = AppColors.Danger,
                title = "Couldn't refresh usage",
                message = error,
                actionLabel = "Retry",
                onAction = onRefresh,
            )
        }

        if (!notificationsGranted) {
            Spacer(Modifier.height(14.dp))
            BannerCard(
                icon = Icons.Rounded.NotificationsOff,
                tint = AppColors.Warning,
                title = "Notifications are off",
                message = "Turn them on to get alerts when your limits reset.",
                actionLabel = "Enable",
                onAction = onEnableNotifications,
            )
        }

        if (!exactAlarmsGranted) {
            Spacer(Modifier.height(14.dp))
            BannerCard(
                icon = Icons.Rounded.Alarm,
                tint = AppColors.Warning,
                title = "Exact alarms are off",
                message = "Reset reminders still arrive, but Android may delay them by a few minutes.",
                actionLabel = "Allow",
                onAction = { openExactAlarmSettings(context) },
            )
        }

        Spacer(Modifier.height(18.dp))
        if (account != null) {
            val displayWindows: List<WindowState> = when (provider) {
                Provider.ANTIGRAVITY -> snapshot.sortedWindows()
                else -> provider.windows.map { kind ->
                    snapshot.windows[kind.key] ?: WindowState(kind = kind)
                }
            }
            if (displayWindows.isEmpty()) {
                AppCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = "No Antigravity limits yet",
                        style = MaterialTheme.typography.titleSmall,
                        color = AppColors.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Tap refresh to read your quotas from the Antigravity CLI in Termux.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                }
            }
            displayWindows.forEachIndexed { index, window ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                WindowCard(
                    window = window,
                    inverseMode = state.settings.inverseUsage,
                    gaugeStyle = state.settings.gaugeStyle,
                    nowMs = nowMs,
                    reminderEnabled = state.settings.isReminderEnabled(account.id, window.id),
                    onReminderToggle = { enabled ->
                        onUpdateSettings(state.settings.withReminderEnabled(account.id, window.id, enabled))
                    },
                )
            }
        }

        val credits = snapshot.resetCredits
        if (credits != null && credits > 0) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = "$credits reset credit${if (credits == 1) "" else "s"} available",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun AccountTabs(
    accounts: List<AccountSummary>,
    activeId: AccountId?,
    onSelect: (AccountId) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        accounts.forEach { account ->
            val selected = account.id == activeId
            val shape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(if (selected) AppColors.CardElevated else AppColors.Card)
                    .border(1.dp, if (selected) AppColors.BorderStrong else AppColors.Border, shape)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(account.id) })
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = accountTabTitle(accounts, account),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) AppColors.TextPrimary else AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun accountTabTitle(accounts: List<AccountSummary>, account: AccountSummary): String {
    val sameProviderCount = accounts.count { it.provider == account.provider }
    if (sameProviderCount <= 1) return account.provider.shortName
    val compact = when (account.provider) {
        Provider.CODEX, Provider.CLAUDE, Provider.ANTIGRAVITY -> if ('@' in account.identifier) {
            account.identifier.substringBefore('@')
        } else {
            account.identifier
        }

        Provider.OPENCODE_GO -> account.identifier.removePrefix("API key ").ifBlank { account.identifier }
    }
    return "${account.provider.shortName} · $compact"
}

private data class WindowStatus(val label: String, val color: Color)

private fun windowStatus(usedPercent: Int?, hitLimit: Boolean = false): WindowStatus? = when {
    usedPercent == null -> WindowStatus("No data", AppColors.TextSecondary)
    hitLimit || usedPercent >= 100 -> WindowStatus("Limit reached", AppColors.Danger)
    usedPercent >= 80 -> WindowStatus("Near limit", AppColors.Warning)
    else -> null
}

@Composable
private fun ResetCountdown(
    resetInText: String,
    resetAt: Long?,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = "Resets in",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = resetInText,
            style = MaterialTheme.typography.titleLarge,
            color = AppColors.TextPrimary,
        )
        if (resetAt != null && resetAt > nowMs) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = Formatters.formatAbsoluteTime(resetAt, nowMs),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun WindowCard(
    window: WindowState,
    inverseMode: Boolean,
    gaugeStyle: GaugeStyle,
    nowMs: Long,
    reminderEnabled: Boolean,
    onReminderToggle: (Boolean) -> Unit,
) {
    val used = window.usedPercent
    val shownPercent = used?.let { if (inverseMode) 100 - it else it }
    val gaugeLabel = if (inverseMode) "free" else "used"
    val resetAt = window.resetAtMs
    val status = windowStatus(used, window.hitLimit)
    val resetInText = when {
        resetAt == null -> "No active window"
        resetAt > nowMs -> Formatters.formatCountdown(resetAt - nowMs)
        else -> "Any moment now"
    }

    AppCard(contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = window.title,
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            if (status != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(status.color),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = status.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = status.color,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        when (gaugeStyle) {
            GaugeStyle.RING -> Row(verticalAlignment = Alignment.CenterVertically) {
                RingGauge(
                    progress = (shownPercent ?: 0) / 100f,
                    color = AppColors.Accent,
                    diameter = 104.dp,
                    strokeWidth = 8.dp,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = shownPercent?.toString() ?: "—",
                                style = MaterialTheme.typography.headlineMedium,
                                color = AppColors.TextPrimary,
                            )
                            Text(
                                text = "%",
                                style = MaterialTheme.typography.titleSmall,
                                color = AppColors.TextSecondary,
                                modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
                            )
                        }
                        Text(
                            text = gaugeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.TextTertiary,
                        )
                    }
                }

                Spacer(Modifier.width(16.dp))

                ResetCountdown(
                    resetInText = resetInText,
                    resetAt = resetAt,
                    nowMs = nowMs,
                    modifier = Modifier.weight(1f),
                )
            }

            GaugeStyle.METER -> Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = shownPercent?.toString() ?: "—",
                            style = MaterialTheme.typography.headlineMedium,
                            color = AppColors.TextPrimary,
                        )
                        Text(
                            text = "%",
                            style = MaterialTheme.typography.titleSmall,
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = gaugeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.TextTertiary,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                MeterBar(
                    progress = (shownPercent ?: 0) / 100f,
                    color = AppColors.Accent,
                    height = 10.dp,
                )
                Spacer(Modifier.height(16.dp))
                ResetCountdown(
                    resetInText = resetInText,
                    resetAt = resetAt,
                    nowMs = nowMs,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = AppColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = reminderEnabled,
                    role = Role.Switch,
                    onValueChange = onReminderToggle,
                )
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Reset reminder",
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (reminderEnabled) {
                        "Alert when this window resets"
                    } else {
                        "Off — no alert when this window resets"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = reminderEnabled,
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
}
