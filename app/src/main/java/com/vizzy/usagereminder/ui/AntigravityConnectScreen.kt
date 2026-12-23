package com.vizzy.usagereminder.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vizzy.usagereminder.network.AntigravityCliClient
import com.vizzy.usagereminder.ui.theme.AppColors

private const val TERMUX_FDROID_URL = "https://f-droid.org/packages/com.termux/"
private const val TERMUX_GITHUB_URL = "https://github.com/termux/termux-app/releases"
private const val INSTALL_CLI_COMMAND =
    "pkg update && pkg install -y curl coreutils && curl -fsSL https://antigravity.google/cli/install.sh | bash"
private const val LOGIN_COMMAND = "~/.local/bin/agy login --no-browser"
private const val ALLOW_EXTERNAL_COMMAND = "mkdir -p ~/.termux\n" +
    "grep -q '^allow-external-apps=true$' ~/.termux/termux.properties 2>/dev/null || " +
    "echo 'allow-external-apps=true' >> ~/.termux/termux.properties\n" +
    "termux-reload-settings"
private const val CHECK_COMMAND = "~/.local/bin/agy usage --json"

@Composable
fun AntigravityConnectScreen(
    state: AntigravityConnectUiState,
    onCancel: () -> Unit,
    onConnect: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenUsageReminderSettings: () -> Unit,
    onOpenTermuxSettings: () -> Unit,
    onOpenTermux: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val termuxInstalled = remember(refreshTick) { AntigravityCliClient.isTermuxInstalled(context) }
    val permissionGranted = remember(refreshTick) { AntigravityCliClient.hasRunCommandPermission(context) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refreshTick++ }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .systemBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel",
                    tint = AppColors.TextPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Connect Google Antigravity",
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
            Text(
                text = "Usage Reminder reads your Antigravity quotas by running the official " +
                    "Antigravity CLI inside Termux. It works with Google AI Ultra, Pro, and Plus " +
                    "accounts, and it does not receive your Google password or OAuth token.",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
            )

            Spacer(Modifier.height(16.dp))
            AppCard(contentPadding = PaddingValues(0.dp)) {
                StatusRow(
                    title = "Termux",
                    detail = if (termuxInstalled) {
                        "Installed with command support"
                    } else {
                        "Not installed, or this build lacks RUN_COMMAND"
                    },
                    ok = termuxInstalled,
                )
                HorizontalDivider(color = AppColors.Border)
                StatusRow(
                    title = "Termux RUN_COMMAND permission",
                    detail = if (permissionGranted) "Granted" else "Not granted yet — enable in Step 4",
                    ok = permissionGranted,
                )
            }

            Spacer(Modifier.height(16.dp))
            SetupStepCard(
                step = "1",
                title = "Install Termux",
                description = "Install the latest Termux from F-Droid or GitHub. Avoid the older " +
                    "Google Play build; it may not include the RUN_COMMAND feature.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryButton(
                        text = "F-Droid",
                        onClick = { onOpenUrl(TERMUX_FDROID_URL) },
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryButton(
                        text = "GitHub releases",
                        onClick = { onOpenUrl(TERMUX_GITHUB_URL) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = "Open Termux",
                    onClick = onOpenTermux,
                    enabled = termuxInstalled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(12.dp))
            SetupStepCard(
                step = "2",
                title = "Install the official Antigravity CLI",
                description = "Open Termux, paste this command, and wait for the installer to finish. " +
                    "It selects Google's native Android build, so no glibc or proot setup is needed.",
            ) {
                CommandBlock(
                    command = INSTALL_CLI_COMMAND,
                    onCopy = { onCopyCommand("Antigravity CLI install command", INSTALL_CLI_COMMAND) },
                )
            }

            Spacer(Modifier.height(12.dp))
            SetupStepCard(
                step = "3",
                title = "Sign in with Google",
                description = "Paste this command in Termux, open the printed link in your browser, " +
                    "approve access, and paste the code back into Termux.",
            ) {
                CommandBlock(
                    command = LOGIN_COMMAND,
                    onCopy = { onCopyCommand("Antigravity login command", LOGIN_COMMAND) },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "If the installer placed agy somewhere else, use `agy login --no-browser` instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextTertiary,
                )
            }

            Spacer(Modifier.height(12.dp))
            SetupStepCard(
                step = "4",
                title = "Enable RUN_COMMAND in Termux and Android",
                description = "RUN_COMMAND lets Usage Reminder run the Antigravity CLI inside " +
                    "Termux. It has two parts: allow external app commands in Termux, then grant " +
                    "Usage Reminder the Android permission \"Run commands in Termux environment\".",
            ) {
                Text(
                    text = "Part 1 — run this block in Termux:",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                CommandBlock(
                    command = ALLOW_EXTERNAL_COMMAND,
                    onCopy = { onCopyCommand("Termux RUN_COMMAND setup", ALLOW_EXTERNAL_COMMAND) },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "If termux-reload-settings isn't available, force-close and reopen Termux.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextTertiary,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Part 2 — grant the RUN_COMMAND permission:",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                SecondaryButton(
                    text = if (permissionGranted) "RUN_COMMAND granted" else "Grant RUN_COMMAND permission",
                    onClick = {
                        if (termuxInstalled) {
                            permissionLauncher.launch(AntigravityCliClient.PERMISSION_RUN_COMMAND)
                        }
                    },
                    enabled = termuxInstalled && !permissionGranted,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = "Open Usage Reminder app settings",
                    onClick = onOpenUsageReminderSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "If no permission prompt appears, open App settings → Permissions → " +
                        "Additional permissions → Run commands in Termux environment → Allow. " +
                        "On some phones it is listed as RUN_COMMAND.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextTertiary,
                )
            }

            Spacer(Modifier.height(12.dp))
            SetupStepCard(
                step = "5",
                title = "Keep Termux available in the background",
                description = "For automatic checks and reset reminders, set Termux battery usage to " +
                    "Unrestricted. On Xiaomi, Oppo, Vivo, Samsung, and similar phones, also allow " +
                    "auto-start or background activity for Termux.",
            ) {
                SecondaryButton(
                    text = "Open Termux app info",
                    onClick = onOpenTermuxSettings,
                    enabled = termuxInstalled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(12.dp))
            SetupStepCard(
                step = "6",
                title = "Test and connect",
                description = "Usage Reminder will run `agy usage --json` inside Termux and read your " +
                    "Gemini and Claude/GPT model-group limits.",
            ) {
                Text(
                    text = "Optional check in Termux:",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                CommandBlock(
                    command = CHECK_COMMAND,
                    onCopy = { onCopyCommand("Antigravity usage check command", CHECK_COMMAND) },
                )
            }

            if (state.error != null) {
                Spacer(Modifier.height(14.dp))
                BannerCard(
                    icon = Icons.Rounded.ErrorOutline,
                    tint = AppColors.Danger,
                    title = "Couldn't connect",
                    message = state.error,
                )
            }

            Spacer(Modifier.height(18.dp))
            PrimaryButton(
                text = "Test & connect",
                onClick = onConnect,
                loading = state.inProgress,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton(
                text = "Cancel",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
                contentColor = AppColors.TextSecondary,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Only one Antigravity account can be linked at a time because Termux keeps " +
                    "one active agy sign-in. To sign out later, run `agy logout` in Termux or " +
                    "disconnect the account in Settings. Usage Reminder never stores your Google " +
                    "OAuth token; only your account email is kept locally.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SetupStepCard(
    step: String,
    title: String,
    description: String,
    content: @Composable () -> Unit,
) {
    AppCard(contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(AppColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = step,
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.OnAccent,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = AppColors.TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun CommandBlock(
    command: String,
    onCopy: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AppColors.BackgroundElevated)
            .border(1.dp, AppColors.Border, shape)
            .padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 4.dp),
    ) {
        SelectionContainer {
            Text(
                text = command,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = AppColors.TextPrimary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = AppColors.Accent,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Copy",
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.Accent,
                )
            }
        }
    }
}

@Composable
private fun StatusRow(
    title: String,
    detail: String,
    ok: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (ok) AppColors.Success else AppColors.Warning),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = AppColors.TextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
            )
        }
    }
}
