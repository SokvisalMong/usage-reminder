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
import com.vizzy.usagereminder.data.AccountRef
import com.vizzy.usagereminder.data.AccountSummary
import com.vizzy.usagereminder.data.GaugeStyle
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.SettingsStore
import com.vizzy.usagereminder.data.WindowKind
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
        val inverseUsage = SettingsStore(this).settings.value.inverseUsage

        setContent {
            UsageReminderTheme {
                WidgetConfigScreen(
                    initialConfig = initialConfig,
                    accounts = accounts,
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
    var centerName by rememberSaveable { mutableStateOf(initialConfig.ringCenter.name) }
    var gaugeName by rememberSaveable { mutableStateOf(initialConfig.gaugeStyle.name) }
    val selectedAccount = accounts.firstOrNull { it.id.value == accountIdValue } ?: accounts.firstOrNull()
    val provider = selectedAccount?.provider ?: Provider.valueOf(providerName)
    val window = WidgetWindow.valueOf(windowName)
    val center = CompactRingCenter.valueOf(centerName)
    val gaugeStyle = GaugeStyle.valueOf(gaugeName)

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
                window = window,
                center = center,
                gaugeStyle = gaugeStyle,
                inverseUsage = inverseUsage,
                accountLabel = selectedAccount?.accountLine,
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
                                accountIdValue = account.id.value
                                providerName = account.provider.name
                                val selectedWindow = WidgetWindow.valueOf(windowName)
                                val kind = selectedWindow.singleKind
                                if (kind != null && kind !in account.provider.windows) {
                                    windowName = WidgetWindow.FIVE_HOUR.name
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
                            },
                            selected = provider == option,
                            onClick = {
                                providerName = option.name
                                val selectedWindow = WidgetWindow.valueOf(windowName)
                                val kind = selectedWindow.singleKind
                                if (kind != null && kind !in option.windows) {
                                    windowName = WidgetWindow.FIVE_HOUR.name
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel("Limits shown")
            Spacer(Modifier.height(8.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                SelectRow(
                    title = "5-hour limit",
                    subtitle = "5-hour window",
                    selected = window == WidgetWindow.FIVE_HOUR,
                    onClick = { windowName = WidgetWindow.FIVE_HOUR.name },
                )
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                SelectRow(
                    title = "Weekly limit",
                    subtitle = "Weekly window",
                    selected = window == WidgetWindow.WEEKLY,
                    onClick = { windowName = WidgetWindow.WEEKLY.name },
                )
                if (WindowKind.MONTHLY in provider.windows) {
                    HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                    SelectRow(
                        title = "Monthly limit",
                        subtitle = "Monthly window",
                        selected = window == WidgetWindow.MONTHLY,
                        onClick = { windowName = WidgetWindow.MONTHLY.name },
                    )
                }
                HorizontalDivider(color = AppColors.Border, modifier = Modifier.padding(horizontal = 16.dp))
                val multi = provider.windows.size > 2
                SelectRow(
                    title = if (multi) "All limits" else "Both limits",
                    subtitle = if (multi) {
                        "5-hour, weekly and monthly shown together"
                    } else {
                        "5-hour and weekly shown together"
                    },
                    selected = window == WidgetWindow.ALL,
                    onClick = { windowName = WidgetWindow.ALL.name },
                )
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

            if (gaugeStyle == GaugeStyle.RING && window != WidgetWindow.ALL) {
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
                onClick = {
                    onSave(
                        WidgetConfig(
                            accountId = selectedAccount?.id,
                            provider = provider,
                            window = window,
                            ringCenter = center,
                            gaugeStyle = gaugeStyle,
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
    window: WidgetWindow,
    center: CompactRingCenter,
    gaugeStyle: GaugeStyle,
    inverseUsage: Boolean,
    accountLabel: String? = null,
) {
    AppCard(containerColor = AppColors.BackgroundElevated, contentPadding = PaddingValues(16.dp)) {
        if (!accountLabel.isNullOrBlank()) {
            Text(
                text = accountLabel,
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
        }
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
                if (window == WidgetWindow.ALL) {
                    MultiPreview(provider = provider, gaugeStyle = gaugeStyle, inverseUsage = inverseUsage)
                } else {
                    SinglePreview(
                        provider = provider,
                        window = window,
                        center = center,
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
    provider: Provider,
    window: WidgetWindow,
    center: CompactRingCenter,
    gaugeStyle: GaugeStyle,
    inverseUsage: Boolean,
) {
    val kind = window.singleKind ?: WindowKind.FIVE_HOUR
    val used = sampleUsed(kind)
    val shown = if (inverseUsage) 100 - used else used
    val title = WidgetFormat.singleTitle(provider, kind)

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
        provider.windows.forEach { kind ->
            if (gaugeStyle == GaugeStyle.RING) {
                MultiPreviewRow(
                    kind = kind,
                    sampleUsed = sampleUsed(kind),
                    inverseUsage = inverseUsage,
                    resetLine = sampleResetLine(kind),
                )
            } else {
                MultiMeterPreviewRow(
                    kind = kind,
                    sampleUsed = sampleUsed(kind),
                    inverseUsage = inverseUsage,
                    resetLine = sampleResetLine(kind),
                )
            }
        }
    }
}

@Composable
private fun MultiMeterPreviewRow(
    kind: WindowKind,
    sampleUsed: Int,
    inverseUsage: Boolean,
    resetLine: String,
) {
    val shown = if (inverseUsage) 100 - sampleUsed else sampleUsed
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = kind.title,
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
    kind: WindowKind,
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
                text = kind.title,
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
