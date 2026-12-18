package com.vizzy.usagereminder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import com.vizzy.usagereminder.ui.theme.AppColors

@Composable
fun ClaudeSignInScreen(
    state: ClaudeSignInUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpenAuthPage: () -> Unit,
    onCopyAuthUrl: () -> Unit,
    onSubmitInput: (String) -> Unit,
) {
    var manualInput by rememberSaveable { mutableStateOf("") }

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
                    contentDescription = "Cancel sign-in",
                    tint = AppColors.TextPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Sign in with Claude",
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
            when {
                state.error != null -> {
                    BannerCard(
                        icon = Icons.Rounded.ErrorOutline,
                        tint = AppColors.Danger,
                        title = "Sign-in didn't finish",
                        message = state.error,
                    )
                    Spacer(Modifier.height(20.dp))
                    PrimaryButton(
                        text = "Try again",
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton(
                        text = "Back",
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = AppColors.TextSecondary,
                    )
                }

                state.completing -> {
                    CenteredProgress("Finishing sign-in…")
                    Spacer(Modifier.height(22.dp))
                    SecondaryButton(
                        text = "Cancel",
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = AppColors.TextSecondary,
                    )
                }

                state.starting || state.authUrl == null -> CenteredProgress("Starting sign-in…")

                else -> {
                    Text(
                        text = "Open the Claude sign-in page and approve access for Usage Reminder. " +
                            "If the browser cannot return to the app, paste the final redirect URL or code below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextSecondary,
                    )
                    Spacer(Modifier.height(18.dp))
                    PrimaryButton(
                        text = "Open sign-in page",
                        onClick = onOpenAuthPage,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    )
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton(
                        text = "Copy sign-in link",
                        onClick = onCopyAuthUrl,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.Rounded.ContentCopy,
                    )

                    Spacer(Modifier.height(22.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = AppColors.Accent,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Waiting for approval…",
                                style = MaterialTheme.typography.titleSmall,
                                color = AppColors.TextPrimary,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "This screen updates once you approve.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AppColors.TextSecondary,
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))
                    HorizontalDivider(color = AppColors.Border)
                    Spacer(Modifier.height(18.dp))

                    Text(
                        text = "Browser didn't return to the app?",
                        style = MaterialTheme.typography.titleSmall,
                        color = AppColors.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "After approving, copy the localhost URL from the browser's address bar " +
                            "(or the code) and paste it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 3,
                        label = { Text("Redirect URL or code") },
                    )
                    if (state.inputError != null) {
                        Spacer(Modifier.height(12.dp))
                        BannerCard(
                            icon = Icons.Rounded.ErrorOutline,
                            tint = AppColors.Danger,
                            title = "Couldn't use that input",
                            message = state.inputError,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton(
                        text = "Complete sign-in",
                        onClick = { onSubmitInput(manualInput) },
                        enabled = manualInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(Modifier.height(18.dp))
                    SecondaryButton(
                        text = "Cancel",
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        contentColor = AppColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CenteredProgress(label: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = AppColors.Accent, strokeWidth = 2.5.dp)
        Spacer(Modifier.height(18.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.TextSecondary,
        )
    }
}
