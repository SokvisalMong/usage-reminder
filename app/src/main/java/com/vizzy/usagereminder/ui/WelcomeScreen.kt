package com.vizzy.usagereminder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vizzy.usagereminder.ui.theme.AppColors

@Composable
fun WelcomeScreen(
    error: String?,
    onSignIn: () -> Unit,
    onSignInClaude: () -> Unit,
    onConnectOpenCodeGo: () -> Unit,
    onConnectAntigravity: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(40.dp))
        Text(
            text = "Usage Reminder",
            style = MaterialTheme.typography.headlineMedium,
            color = AppColors.TextPrimary,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Tracks your AI usage limits and notifies you when they reset, even when the app is closed. Supports ChatGPT Codex, Claude, OpenCode Go, and Google Antigravity.",
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.TextSecondary,
        )

        if (error != null) {
            Spacer(Modifier.height(20.dp))
            BannerCard(
                icon = Icons.Rounded.ErrorOutline,
                tint = AppColors.Warning,
                title = "Sign in required",
                message = error,
            )
        }

        Spacer(Modifier.height(28.dp))
        PrimaryButton(
            text = "Sign in with ChatGPT",
            onClick = onSignIn,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "You'll get a short code to enter at auth.openai.com. Your password is never shared with this app.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextTertiary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(22.dp))
        SecondaryButton(
            text = "Sign in with Claude",
            onClick = onSignInClaude,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Use your Claude Pro or Max account. You'll approve access in your browser without sharing your password.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextTertiary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(22.dp))
        SecondaryButton(
            text = "Connect OpenCode Go",
            onClick = onConnectOpenCodeGo,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Use an OpenCode Go API key to track its 5-hour, weekly, and monthly quotas. The key stays encrypted on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextTertiary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(22.dp))
        SecondaryButton(
            text = "Connect Google Antigravity",
            onClick = onConnectAntigravity,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Track Gemini and Claude/GPT model-group limits on Google AI Ultra, Pro, and Plus. Requires Termux and the official Antigravity CLI; step-by-step setup is included.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextTertiary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(28.dp))
    }
}
