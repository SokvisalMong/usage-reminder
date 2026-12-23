package com.vizzy.usagereminder.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vizzy.usagereminder.AppGraph
import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.AccountSummary
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.SettingsStore
import com.vizzy.usagereminder.data.UsageSnapshot
import com.vizzy.usagereminder.data.WindowKind
import com.vizzy.usagereminder.data.WindowState
import com.vizzy.usagereminder.data.compactGroupName
import com.vizzy.usagereminder.data.windowCompactLabel
import com.vizzy.usagereminder.ui.AppCard
import com.vizzy.usagereminder.ui.MeterBar
import com.vizzy.usagereminder.ui.PrimaryButton
import com.vizzy.usagereminder.ui.RingGauge
import com.vizzy.usagereminder.ui.SecondaryButton
import com.vizzy.usagereminder.ui.SectionLabel
import com.vizzy.usagereminder.ui.theme.AppColors
import com.vizzy.usagereminder.ui.theme.UsageReminderTheme

/**
 * Configuration screen for the single widget provider. Each placed widget gets its own
 * [WidgetConfig] (which account and limit(s) to show and what sits in the compact ring center).
 */
class UsageWidgetConfigActivity : ComponentActivity() {
    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        AppGraph.ensureInit(applicationContext)
        val configStore = WidgetConfigStore(this)
        val initialConfig = configStore.load(appWidgetId)
        val accounts = AppGraph.connectedAccountSummaries()
        val snapshots = AppGraph.usageStore.loadAll()
        val inverseUsage = SettingsStore(this).settings.value.inverseUsage

        setContent {
            UsageReminderTheme {
                WidgetConfigScreen(
                    initialConfig = initialConfig,
                    accounts = accounts,
                    snapshots = snapshots,
                    inverseUsage = inverseUsage,
                    onCancel = { finish() },
                    onSave = { config ->
                        configStore.save(appWidgetId, config)
                        UsageWidgetProvider.updateWidget(applicationContext, appWidgetId)
                        setResult(RESULT_OK, resultIntent())
                        finish()
                    },
                )
            }
        }
    }

    private fun resultIntent(): Intent =
        Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
}

@Composable
private fun WidgetConfigScreen(
    initialConfig: WidgetConfig,
    accounts: List<AccountSummary>,
    snapshots: Map<AccountId, UsageSnapshot>,
    inverseUsage: Boolean,
    onCancel: () -> Unit,
    onSave: (WidgetConfig) -> Unit,
) {
    val resolvedInitial = resolveWidgetAccount(
        initialConfig,
        accounts.map { AccountRef(it.id, it.provider) },
    )?.let { ref -> accounts.firstOrNull { it.id == ref.id } }
    val initialAccount = accounts.firstOrNull { it.id == initialConfig.accountId }
        ?: resolvedInitial
        ?: accounts.firstOrNull()
    var accountIdValue by rememberSaveable { mutableStateOf(initialAccount?.id?.value.orEmpty()) }
    var providerName by rememberSaveable {
        mutableStateOf(initialAccount?.provider?.name ?: initialConfig.provider.name)
    }
    var windowName by rememberSaveable { mutableStateOf(initialConfig.window.name) }
    var windowIdsText by rememberSaveable { mutableStateOf(initialConfig.windowIds.joinToString("\n")) }
    var centerName by rememberSaveable { mutableStateOf(initialConfig.ringCenter.name) }
    var gaugeName by rememberSaveable { mutableStateOf(initialConfig.gaugeStyle.name) }
    val selectedAccount = accounts.firstOrNull { it.id.value == accountIdValue } ?: accounts.firstOrNull()
    val provider = selectedAccount?.provider ?: Provider.valueOf(providerName)
    val snapshot = selectedAccount?.let { snapshots[it.id] } ?: UsageSnapshot()
    val dynamicWindows = if (provider == Provider.ANTIGRAVITY) snapshot.sortedWindows() else emptyList()
    val dynamicWindowById = dynamicWindows.associateBy { it.id }
    val configuredIds = windowIdsText.split('\n').filter { it.isNotBlank() }
    val effectiveDynamicIds = configuredIds
        .takeIf { ids -> ids.isNotEmpty() && ids.all { it in dynamicWindowById } }
        ?: dynamicWindows.take(1).map { it.id }
    val dynamicSelection = provider == Provider.ANTIGRAVITY
    val legacyWindow = resolveLegacyWindow(provider, windowName)
    val center = CompactRingCenter.valueOf(centerName)
    val gaugeStyle = GaugeStyle.valueOf(gaugeName)
    val singleSelection = if (dynamicSelection) effectiveDynamicIds.size == 1 else legacyWindow != WidgetWindow.ALL
    val previewSlots: List<PreviewSlot> = when {
        dynamicSelection -> effectiveDynamicIds.mapNotNull { id ->
            val window = dynamicWindowById[id] ?: return@mapNotNull null
            PreviewSlot(
                singleTitle = WidgetFormat.singleTitle(provider, window.kind, window.groupName),
                multiLabel = if (window.groupName.isNullOrBlank()) {
                    window.kind.title
                } else {
                    windowCompactLabel(window.kind, window.groupName)
                },
                kind = window.kind,
            )
        }

        legacyWindow == WidgetWindow.ALL -> provider.windows.map { kind ->
            PreviewSlot(
                singleTitle = WidgetFormat.singleTitle(provider, kind),
                multiLabel = kind.title,
                kind = kind,
            )
        }

        else -> {
            val kind = legacyWindow.singleKind ?: provider.windows.firstOrNull() ?: WindowKind.FIVE_HOUR
            listOf(
                PreviewSlot(
                    singleTitle = WidgetFormat.singleTitle(provider, kind),
                    multiLabel = kind.title,
                    kind = kind,
                ),
            )
        }
    }
    val limitChoices: List<LimitChoice> = if (dynamicSelection) {
        dynamicLimitChoices(dynamicWindows, effectiveDynamicIds) { ids -> windowIdsText = ids.joinToString("\n") }
    } else {
        legacyLimitChoices(provider, legacyWindow) { window ->
            windowName = window.name
            windowIdsText = ""
        }
    }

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
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Cancel",
                    tint = AppColors.TextPrimary,
                )
            }
            Text(
                text = "Set up widget",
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
            PreviewCard(
                provider = provider,
                slots = previewSlots,
                center = center,
                gaugeStyle = gaugeStyle,
                inverseUsage = inverseUsage,
            )

            Spacer(Modifier.height(20.dp))
            if (accounts.isNotEmpty()) {
                SectionLabel("Account")
                Spacer(Modifier.height(8.dp))
                AppCard(contentPadding = PaddingValues(0.dp)) {
                    accounts.forEachIndexed { index, account ->
                        if (index > 0) {
                            HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                        SelectRow(
                            title = account.provider.displayName,
                            subtitle = account.accountLine,
                            selected = selectedAccount?.id == account.id,
                            onClick = {
                                if (accountIdValue != account.id.value) {
                                    accountIdValue = account.id.value
                                    providerName = account.provider.name
                                    windowIdsText = ""
                                    windowName = resolveLegacyWindow(account.provider, windowName).name
                                }
                            },
                        )
                    }
                }
            } else {
                SectionLabel("Provider")
                Spacer(Modifier.height(8.dp))
                AppCard(contentPadding = PaddingValues(0.dp)) {
                    Provider.entries.forEachIndexed { index, option ->
                        if (index > 0) {
                            HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                        SelectRow(
                            title = option.displayName,
                            subtitle = when (option) {
                                Provider.CODEX -> "ChatGPT Codex account"
                                Provider.OPENCODE_GO -> "OpenCode Go API key"
                                Provider.CLAUDE -> "Claude account"
                                Provider.ANTIGRAVITY -> "Google Antigravity account (Termux)"
                            },
                            selected = provider == option,
                            onClick = {
                                if (providerName != option.name || accountIdValue.isNotEmpty()) {
                                    providerName = option.name
                                    windowIdsText = ""
                                    windowName = resolveLegacyWindow(option, windowName).name
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel("Limits shown")
            Spacer(Modifier.height(8.dp))
            if (limitChoices.isEmpty()) {
                AppCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = "No Antigravity limits are available yet. Close this screen, refresh " +
                            "Usage Reminder on Home, and try again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                }
            } else {
                AppCard(contentPadding = PaddingValues(0.dp)) {
                    limitChoices.forEachIndexed { index, choice ->
                        if (index > 0) {
                            HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                        SelectRow(
                            title = choice.title,
                            subtitle = choice.subtitle,
                            selected = choice.selected,
                            onClick = choice.onClick,
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel("Gauge style")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                SelectRow(
                    title = "Ring",
                    subtitle = "Circular ring gauge",
                    selected = gaugeStyle == GaugeStyle.RING,
                    onClick = { gaugeName = GaugeStyle.RING.name },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                SelectRow(
                    title = "Meter bar",
                    subtitle = "Horizontal progress bar",
                    selected = gaugeStyle == GaugeStyle.METER,
                    onClick = { gaugeName = GaugeStyle.METER.name },
                )
            }

            if (gaugeStyle == GaugeStyle.RING && singleSelection) {
                Spacer(Modifier.height(20.dp))
                SectionLabel("Ring center")
                Spacer(Modifier.height(8.dp))
                AppCard(contentPadding = PaddingValues(0.dp)) {
                    SelectRow(
                        title = "Reset time",
                        subtitle = "Show the reset clock in the ring",
                        selected = center == CompactRingCenter.RESET_TIME,
                        onClick = { centerName = CompactRingCenter.RESET_TIME.name },
                    )
                    HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                    SelectRow(
                        title = "Usage percentage",
                        subtitle = "Show the percent in the ring; reset time moves below",
                        selected = center == CompactRingCenter.PERCENT,
                        onClick = { centerName = CompactRingCenter.PERCENT.name },
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            PrimaryButton(
                text = "Save widget",
                enabled = !dynamicSelection || effectiveDynamicIds.isNotEmpty(),
                onClick = {
                    onSave(
                        WidgetConfig(
                            accountId = selectedAccount?.id,
                            provider = provider,
                            window = if (dynamicSelection) WidgetWindow.ALL else legacyWindow,
                            ringCenter = center,
                            gaugeStyle = gaugeStyle,
                            windowIds = if (dynamicSelection) effectiveDynamicIds else emptyList(),
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton(
                text = "Cancel",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
                contentColor = AppColors.TextSecondary,
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

private data class LimitChoice(
    val title: String,
    val subtitle: String,
    val selected: Boolean,
    val onClick: () -> Unit,
)

private data class PreviewSlot(
    val singleTitle: String,
    val multiLabel: String,
    val kind: WindowKind,
)

private fun resolveLegacyWindow(provider: Provider, windowName: String): WidgetWindow {
    val requested = WidgetWindow.entries.firstOrNull { it.name == windowName } ?: WidgetWindow.FIVE_HOUR
    if (requested == WidgetWindow.ALL) return requested
    val kind = requested.singleKind
    return if (kind != null && kind in provider.windows) requested else WidgetWindow.FIVE_HOUR
}

private fun legacyLimitChoices(
    provider: Provider,
    selected: WidgetWindow,
    onSelect: (WidgetWindow) -> Unit,
): List<LimitChoice> = buildList {
    add(
        LimitChoice(
            title = "5-hour limit",
            subtitle = "5-hour window",
            selected = selected == WidgetWindow.FIVE_HOUR,
            onClick = { onSelect(WidgetWindow.FIVE_HOUR) },
        ),
    )
    add(
        LimitChoice(
            title = "Weekly limit",
            subtitle = "Weekly window",
            selected = selected == WidgetWindow.WEEKLY,
            onClick = { onSelect(WidgetWindow.WEEKLY) },
        ),
    )
    if (WindowKind.MONTHLY in provider.windows) {
        add(
            LimitChoice(
                title = "Monthly limit",
                subtitle = "Monthly window",
                selected = selected == WidgetWindow.MONTHLY,
                onClick = { onSelect(WidgetWindow.MONTHLY) },
            ),
        )
    }
    val multi = provider.windows.size > 2
    add(
        LimitChoice(
            title = if (multi) "All limits" else "Both limits",
            subtitle = if (multi) {
                "5-hour, weekly and monthly shown together"
            } else {
                "5-hour and weekly shown together"
            },
            selected = selected == WidgetWindow.ALL,
            onClick = { onSelect(WidgetWindow.ALL) },
        ),
    )
}

private fun dynamicLimitChoices(
    windows: List<WindowState>,
    selectedIds: List<String>,
    onSelect: (List<String>) -> Unit,
): List<LimitChoice> {
    if (windows.isEmpty()) return emptyList()
    val choices = mutableListOf<LimitChoice>()
    val groups = windows.groupBy { it.groupName?.takeIf { name -> name.isNotBlank() } ?: "Antigravity" }
    for ((groupName, groupWindows) in groups) {
        if (groupWindows.size > 1) {
            val ids = groupWindows.map { it.id }
            val compact = compactGroupName(groupName)
            choices += LimitChoice(
                title = if (groupWindows.size == 2) "Both $compact limits" else "All $compact limits",
                subtitle = groupWindows.joinToString(" + ") { it.kind.shortLabel },
                selected = selectedIds.toSet() == ids.toSet(),
                onClick = { onSelect(ids) },
            )
        }
        groupWindows.forEach { window ->
            choices += LimitChoice(
                title = window.title,
                subtitle = "${window.kind.shortLabel} window",
                selected = selectedIds == listOf(window.id),
                onClick = { onSelect(listOf(window.id)) },
            )
        }
    }
    return choices
}

@Composable
private fun SelectRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = AppColors.TextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
            )
        }
        Spacer(Modifier.width(12.dp))
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = AppColors.Accent,
                unselectedColor = AppColors.TextTertiary,
            ),
        )
    }
}

@Composable
private fun PreviewCard(
    provider: Provider,
    slots: List<PreviewSlot>,
    center: CompactRingCenter,
    gaugeStyle: GaugeStyle,
    inverseUsage: Boolean,
) {
    AppCard(containerColor = AppColors.BackgroundElevated, contentPadding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(210.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppColors.Card)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    slots.isEmpty() -> Text(
                        text = "No limits available",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )

                    slots.size == 1 -> SinglePreview(
                        slot = slots.first(),
                        center = center,
                        gaugeStyle = gaugeStyle,
                        inverseUsage = inverseUsage,
                    )

                    else -> MultiPreview(
                        provider = provider,
                        slots = slots,
                        gaugeStyle = gaugeStyle,
                        inverseUsage = inverseUsage,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Sample preview · resizes on your home screen",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun sampleUsed(kind: WindowKind): Int = when (kind) {
    WindowKind.FIVE_HOUR -> 49
    WindowKind.WEEKLY -> 18
    WindowKind.MONTHLY -> 7
}

private fun sampleResetLine(kind: WindowKind): String = when (kind) {
    WindowKind.FIVE_HOUR -> "Resets today"
    WindowKind.WEEKLY -> "Resets Tue"
    WindowKind.MONTHLY -> "Resets Dec 25"
}

private fun sampleResetFootnote(kind: WindowKind): String = when (kind) {
    WindowKind.FIVE_HOUR -> "Resets 6:02\u00A0AM"
    WindowKind.WEEKLY -> "Resets Tue 6:02\u00A0AM"
    WindowKind.MONTHLY -> "Resets Dec 25"
}

@Composable
private fun SinglePreview(
    slot: PreviewSlot,
    center: CompactRingCenter,
    gaugeStyle: GaugeStyle,
    inverseUsage: Boolean,
) {
    val kind = slot.kind
    val used = sampleUsed(kind)
    val shown = if (inverseUsage) 100 - used else used
    val title = slot.singleTitle

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = AppColors.Accent,
        )
        Spacer(Modifier.height(4.dp))
        if (gaugeStyle == GaugeStyle.RING) {
            RingGauge(
                progress = shown / 100f,
                color = AppColors.Accent,
                diameter = 82.dp,
                strokeWidth = 7.dp,
            ) {
                Text(
                    text = if (center == CompactRingCenter.RESET_TIME) "6:02\u00A0AM" else "$shown%",
                    fontSize = if (center == CompactRingCenter.RESET_TIME) 15.sp else 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (center == CompactRingCenter.RESET_TIME) {
                    "$shown% ${if (inverseUsage) "free" else "used"}"
                } else {
                    sampleResetFootnote(kind)
                },
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = "$shown% ${if (inverseUsage) "free" else "used"}",
                style = MaterialTheme.typography.titleMedium,
                color = AppColors.TextPrimary,
                maxLines = 1,
            )
            Spacer(Modifier.height(10.dp))
            MeterBar(
                progress = shown / 100f,
                color = AppColors.Accent,
                height = 8.dp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = sampleResetFootnote(kind),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MultiPreview(
    provider: Provider,
    slots: List<PreviewSlot>,
    gaugeStyle: GaugeStyle,
    inverseUsage: Boolean,
) {
    Column(
        modifier = if (gaugeStyle == GaugeStyle.METER) Modifier.fillMaxWidth() else Modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = provider.displayName,
            style = MaterialTheme.typography.labelMedium,
            color = AppColors.TextSecondary,
        )
        slots.forEach { slot ->
            if (gaugeStyle == GaugeStyle.RING) {
                MultiPreviewRow(
                    title = slot.multiLabel,
                    sampleUsed = sampleUsed(slot.kind),
                    inverseUsage = inverseUsage,
                    resetLine = sampleResetLine(slot.kind),
                )
            } else {
                MultiMeterPreviewRow(
                    title = slot.multiLabel,
                    sampleUsed = sampleUsed(slot.kind),
                    inverseUsage = inverseUsage,
                    resetLine = sampleResetLine(slot.kind),
                )
            }
        }
    }
}

@Composable
private fun MultiMeterPreviewRow(
    title: String,
    sampleUsed: Int,
    inverseUsage: Boolean,
    resetLine: String,
) {
    val shown = if (inverseUsage) 100 - sampleUsed else sampleUsed
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.Accent,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Text(
                text = "$shown%",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.TextPrimary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(3.dp))
        MeterBar(
            progress = shown / 100f,
            color = AppColors.Accent,
            height = 5.dp,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = "$resetLine · 6:02\u00A0AM",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MultiPreviewRow(
    title: String,
    sampleUsed: Int,
    inverseUsage: Boolean,
    resetLine: String,
) {
    val shown = if (inverseUsage) 100 - sampleUsed else sampleUsed
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RingGauge(
            progress = shown / 100f,
            color = AppColors.Accent,
            diameter = 40.dp,
            strokeWidth = 4.dp,
        ) {
            Text(
                text = "$shown%",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.TextPrimary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.Accent,
            )
            Text(
                text = "6:02 AM",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.TextPrimary,
                maxLines = 1,
            )
            Text(
                text = resetLine,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}
