package com.vizzy.usagereminder.data

enum class Provider(
    val key: String,
    val displayName: String,
    val shortName: String,
) {
    CODEX("codex", "ChatGPT Codex", "Codex"),
    OPENCODE_GO("opencode_go", "OpenCode Go", "OpenCode Go");

    val windows: List<WindowKind>
        get() = when (this) {
            CODEX -> listOf(WindowKind.FIVE_HOUR, WindowKind.WEEKLY)
            OPENCODE_GO -> listOf(WindowKind.FIVE_HOUR, WindowKind.WEEKLY, WindowKind.MONTHLY)
        }

    companion object {
        fun fromKey(key: String?): Provider? = entries.firstOrNull { it.key == key }
    }
}

enum class WindowKind(val key: String, val title: String, val shortLabel: String) {
    FIVE_HOUR("five_hour", "5-hour limit", "5-hour"),
    WEEKLY("weekly", "Weekly limit", "Weekly"),
    MONTHLY("monthly", "Monthly limit", "Monthly");

    companion object {
        fun fromKey(key: String?): WindowKind? = entries.firstOrNull { it.key == key }
    }
}

data class WindowState(
    val kind: WindowKind,
    val usedPercent: Int? = null,
    val resetAtMs: Long? = null,
    val notifiedResetAtMs: Long? = null,
    val hitLimit: Boolean = false,
    /** True once any usage has been observed in the current window. */
    val hasUsage: Boolean = (usedPercent ?: 0) > 0,
)

data class WindowObservation(
    val usedPercent: Int?,
    val resetAtMs: Long?,
    /**
     * Raw (unrounded) usage was above zero. The API reports a rolling `reset_at` while a
     * window is still unused; `usedPercent` alone can round tiny usage down to 0.
     */
    val hasUsage: Boolean = (usedPercent ?: 0) > 0,
    /** Whether the provider reports this window as exhausted (100% or `rate-limited`). */
    val limitReached: Boolean = (usedPercent ?: 0) >= 100,
)

data class ResetEvent(
    val kind: WindowKind,
    val resetAtMs: Long,
    val usedPercentBefore: Int?,
    val hitLimitBefore: Boolean,
)

data class ParsedUsage(
    val planType: String?,
    val windows: Map<WindowKind, WindowObservation>,
    val resetCredits: Int?,
    val limitReached: Boolean?,
)

class UsageParseException(message: String) : Exception(message)

data class UsageSnapshot(
    val planType: String? = null,
    val email: String? = null,
    val windows: Map<WindowKind, WindowState> = emptyMap(),
    val resetCredits: Int? = null,
    val lastUpdatedAtMs: Long? = null,
    val lastError: String? = null,
)

data class AppSettings(
    val reminders: Map<Provider, Map<WindowKind, Boolean>> = defaultReminders(),
    val onlyWhenLimitHit: Boolean = false,
    val inverseUsage: Boolean = false,
) {
    fun isReminderEnabled(provider: Provider, kind: WindowKind): Boolean =
        reminders[provider]?.get(kind) ?: true

    fun withReminderEnabled(provider: Provider, kind: WindowKind, enabled: Boolean): AppSettings {
        val providerReminders = (reminders[provider] ?: emptyMap()) + (kind to enabled)
        return copy(reminders = reminders + (provider to providerReminders))
    }

    companion object {
        fun defaultReminders(): Map<Provider, Map<WindowKind, Boolean>> =
            Provider.entries.associateWith { provider ->
                provider.windows.associateWith { true }
            }
    }
}

sealed interface StoredCredential {
    val provider: Provider
}

data class CodexCredential(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val accountId: String? = null,
    val email: String? = null,
    val planType: String? = null,
) : StoredCredential {
    override val provider: Provider get() = Provider.CODEX
}

data class OpenCodeGoCredential(
    val apiKey: String,
) : StoredCredential {
    override val provider: Provider get() = Provider.OPENCODE_GO
}
