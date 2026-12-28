package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AntigravityCredential
import com.vizzy.usagereminder.data.AntigravityUsageParser
import com.vizzy.usagereminder.data.AuthStore
import com.vizzy.usagereminder.data.UsageParseException
import com.vizzy.usagereminder.data.VerifiedAccount
import com.vizzy.usagereminder.network.AntigravityCliClient
import com.vizzy.usagereminder.network.AntigravityCliOutcome
import com.vizzy.usagereminder.network.UsageNetwork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AntigravityConnectionException(message: String) : Exception(message)

/**
 * Manages the single Google Antigravity link backed by the Termux CLI login. No Google tokens
 * are stored here; the CLI keeps its own credentials and Usage Reminder only remembers which
 * local account is connected.
 */
class AntigravityRepository(
    private val authStore: AuthStore,
    private val client: AntigravityCliClient,
    private val network: UsageNetwork,
) {
    private val _credentials = MutableStateFlow(
        authStore.loadAll().values
            .filterIsInstance<AntigravityCredential>()
            .associateBy { it.id },
    )
    val credentials: StateFlow<Map<AccountId, AntigravityCredential>> = _credentials.asStateFlow()

    fun currentCredentials(): Collection<AntigravityCredential> = _credentials.value.values

    fun currentCredential(accountId: AccountId): AntigravityCredential? = _credentials.value[accountId]

    /** Verifies that Termux can run `agy usage --json` before saving the local link. */
    suspend fun connect(): VerifiedAccount {
        network.blockReason()?.let { throw AntigravityConnectionException(it.message) }
        val usage = when (val outcome = client.fetchUsage()) {
            is AntigravityCliOutcome.Unavailable -> throw AntigravityConnectionException(outcome.message)
            is AntigravityCliOutcome.Usage -> {
                try {
                    AntigravityUsageParser.parse(outcome.stdout, System.currentTimeMillis())
                } catch (_: UsageParseException) {
                    throw AntigravityConnectionException(
                        "Antigravity returned an unexpected usage response. Update the CLI in Termux and try again.",
                    )
                }
            }
        }
        val email = client.loginStatusEmail()
        val existing = _credentials.value.values.firstOrNull()
        val credential = AntigravityCredential(
            id = existing?.id ?: AccountId.new(),
            email = email ?: existing?.email,
        )
        authStore.save(credential)
        // Termux holds one active agy login, so the link always replaces any older local entry.
        _credentials.value = mapOf(credential.id to credential)
        return VerifiedAccount(credential.id, usage)
    }

    fun disconnect(accountId: AccountId) {
        authStore.clear(accountId)
        _credentials.value = _credentials.value - accountId
    }
}
