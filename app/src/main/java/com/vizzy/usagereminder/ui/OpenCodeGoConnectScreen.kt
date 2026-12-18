package com.vizzy.usagereminder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vizzy.usagereminder.ui.theme.AppColors

@Composable
fun OpenCodeGoConnectScreen(
    state: OpenCodeGoConnectUiState,
    onCancel: () -> Unit,
    onConnect: (String) -> Unit,
    onOpenAuthPage: () -> Unit,
) {
    var apiKey by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel",
                    tint = AppColors.TextPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Connect OpenCode Go",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.TextPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 24.dp, bottom = 24.dp),
        ) {
            Text(
                text = "Paste your OpenCode Go API key. Usage Reminder uses it to read your 5-hour, weekly, and monthly quotas.",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.inProgress,
                singleLine = true,
                label = { Text("API key") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Create a key at opencode.ai/auth. The key is validated and stored encrypted on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextTertiary,
            )

            if (state.error != null) {
                Spacer(Modifier.height(18.dp))
                BannerCard(
                    icon = Icons.Rounded.ErrorOutline,
                    tint = AppColors.Danger,
                    title = "Couldn't connect",
                    message = state.error,
                )
            }

            Spacer(Modifier.height(24.dp))
            PrimaryButton(
                text = "Connect",
                onClick = { onConnect(apiKey.trim()) },
                enabled = apiKey.isNotBlank(),
                loading = state.inProgress,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            SecondaryButton(
                text = "Open opencode.ai/auth",
                onClick = onOpenAuthPage,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton(
                text = "Cancel",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
                contentColor = AppColors.TextSecondary,
            )
        }
    }
}
