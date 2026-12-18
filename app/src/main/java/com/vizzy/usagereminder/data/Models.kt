package com.vizzy.usagereminder.data

import com.vizzy.usagereminder.util.Formatters
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Locally assigned identity for one connected account. Legacy single-account installs keep
 * their provider key ("codex", "opencode_go") as the account id after migration.
 */
@JvmInline
value class AccountId(val value: String) {
    companion object {
        fun new(): AccountId = AccountId(UUID.randomUUID().toString())

        fun legacy(provider: Provider): AccountId = AccountId(provider.key)
    }
}

data class AccountRef(
    val id: AccountId,
    val provider: Provider,
)

/** Display-facing summary of one connected account. */
data class AccountSummary(
    val id: AccountId,
    val provider: Provider,
    val identifier: String,
    val planLabel: String?,
) {
    val accountLine: String
        get() = listOfNotNull(planLabel, identifier).joinToString(" · ")
}

fun Iterable<AccountSummary>.sortedForDisplay(): List<AccountSummary> =
    sortedWith(
        compareBy<AccountSummary> { it.provider.ordinal }
            .thenBy { it.identifier.lowercase() }
            .thenBy { it.id.value },
    )

enum class Provider(
    val key: String,
    val displayName: String,
    val shortName: String,
) {
    CODEX("codex", "ChatGPT Codex", "Codex"),
    OPENCODE_GO("opencode_go", "OpenCode Go", "OpenCode Go"),
    CLAUDE("claude", "Claude", "Claude");

    val windows: List<WindowKind>
        get() = when (this) {
            CODEX -> listOf(WindowKind.FIVE_HOUR, WindowKind.WEEKLY)
            OPENCODE_GO -> listOf(WindowKind.FIVE_HOUR, WindowKind.WEEKLY, WindowKind.MONTHLY)
            CLAUDE -> listOf(WindowKind.FIVE_HOUR, WindowKind.WEEKLY)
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

enum class RefreshInterval(val key: String, val minutes: Long) {
    MINUTES_15("15", 15),
    MINUTES_30("30", 30),
    HOURS_1("60", 60),
    HOURS_3("180", 180),
    HOURS_6("360", 360),
    HOURS_12("720", 720),
    HOURS_24("1440", 1440);

    val label: String
        get() = when (this) {
            MINUTES_15 -> "Every 15 minutes"
            MINUTES_30 -> "Every 30 minutes"
            HOURS_1 -> "Every hour"
            HOURS_3 -> "Every 3 hours"
            HOURS_6 -> "Every 6 hours"
            HOURS_12 -> "Every 12 hours"
            HOURS_24 -> "Every day"
        }

    companion object {
        fun fromKey(key: String?): RefreshInterval =
            entries.firstOrNull { it.key == key } ?: MINUTES_15
    }
}

enum class GaugeStyle(val key: String) {
    RING("ring"),
    METER("meter");

    companion object {
        fun fromKey(key: String?): GaugeStyle? = entries.firstOrNull { it.key == key }
    }
}

const val MINUTES_PER_DAY = 24 * 60
const val DEFAULT_QUIET_START_MINUTE = 22 * 60
const val DEFAULT_QUIET_END_MINUTE = 7 * 60

/** Whether [minuteOfDay] falls inside the daily window from [startMinute] (inclusive) to [endMinute] (exclusive). */
fun isInQuietHours(minuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean {
    if (startMinute == endMinute) return true
    return if (startMinute < endMinute) {
        minuteOfDay in startMinute until endMinute
    } else {
        minuteOfDay >= startMinute || minuteOfDay < endMinute
    }
}

data class AppSettings(
    val reminders: Map<AccountId, Map<WindowKind, Boolean>> = emptyMap(),
    val onlyWhenLimitHit: Boolean = false,
    val inverseUsage: Boolean = false,
    val gaugeStyle: GaugeStyle = GaugeStyle.RING,
    val refreshInterval: RefreshInterval = RefreshInterval.MINUTES_15,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartMinute: Int = DEFAULT_QUIET_START_MINUTE,
    val quietHoursEndMinute: Int = DEFAULT_QUIET_END_MINUTE,
    val notificationOffDays: Set<DayOfWeek> = emptySet(),
) {
    fun isReminderEnabled(accountId: AccountId, kind: WindowKind): Boolean =
        reminders[accountId]?.get(kind) ?: true

    fun withReminderEnabled(accountId: AccountId, kind: WindowKind, enabled: Boolean): AppSettings {
        val accountReminders = (reminders[accountId] ?: emptyMap()) + (kind to enabled)
        return copy(reminders = reminders + (accountId to accountReminders))
    }

    /** True when automatic reset notifications should be suppressed at [epochMs]. */
    fun isNotificationMutedAt(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val local = Instant.ofEpochMilli(epochMs).atZone(zone)
        if (local.dayOfWeek in notificationOffDays) return true
        if (!quietHoursEnabled) return false
        val minuteOfDay = local.hour * 60 + local.minute
        return isInQuietHours(minuteOfDay, quietHoursStartMinute, quietHoursEndMinute)
    }
}

sealed interface StoredCredential {
    val id: AccountId
    val provider: Provider
}

data class CodexCredential(
    override val id: AccountId,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    /** ChatGPT account id sent as `ChatGPT-Account-Id` (not the local [id]). */
    val accountId: String? = null,
    val email: String? = null,
    val planType: String? = null,
) : StoredCredential {
    override val provider: Provider get() = Provider.CODEX
}

data class OpenCodeGoCredential(
    override val id: AccountId,
    val apiKey: String,
) : StoredCredential {
    override val provider: Provider get() = Provider.OPENCODE_GO
}

data class ClaudeCredential(
    override val id: AccountId,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    /** Anthropic account UUID from the token response/bootstrap (not the local [id]). */
    val accountId: String? = null,
    val email: String? = null,
    /** Organization the grant is scoped to; one account can hold several subscriptions. */
    val organizationId: String? = null,
    val organizationName: String? = null,
    val planType: String? = null,
    val scope: String? = null,
    /** Epoch ms the server says the login grant ends, when reported at sign-in. */
    val refreshExpiresAtMs: Long? = null,
) : StoredCredential {
    override val provider: Provider get() = Provider.CLAUDE
}

fun StoredCredential.accountIdentifier(snapshot: UsageSnapshot? = null): String = when (this) {
    is CodexCredential -> snapshot?.email?.takeIf { it.isNotBlank() }
        ?: email?.takeIf { it.isNotBlank() }
        ?: "ChatGPT account"

    is OpenCodeGoCredential -> "API key ${Formatters.maskApiKey(apiKey)}"

    is ClaudeCredential -> snapshot?.email?.takeIf { it.isNotBlank() }
        ?: email?.takeIf { it.isNotBlank() }
        ?: "Claude account"
}

fun StoredCredential.toSummary(snapshot: UsageSnapshot?): AccountSummary = AccountSummary(
    id = id,
    provider = provider,
    identifier = accountIdentifier(snapshot),
    planLabel = when (this) {
        is CodexCredential -> Formatters.formatPlan(snapshot?.planType ?: planType)
        is OpenCodeGoCredential -> null
        is ClaudeCredential -> (snapshot?.planType ?: planType)?.trim()?.takeIf { it.isNotBlank() }
    },
)
