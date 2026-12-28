package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AuthStore
import com.vizzy.usagereminder.data.OpenCodeGoCredential
import com.vizzy.usagereminder.data.OpenCodeGoUsageParser
import com.vizzy.usagereminder.data.UsageParseException
import com.vizzy.usagereminder.data.VerifiedAccount
import com.vizzy.usagereminder.network.OpenCodeGoApi
import com.vizzy.usagereminder.network.UsageFetchResult
import com.vizzy.usagereminder.network.UsageNetwork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

class OpenCodeGoApiException(message: String, val statusCode: Int? = null) : IOException(message)

/** Manages OpenCode Go API keys: validates each key against the usage endpoint, then stores it encrypted. */
class OpenCodeGoRepository(
    private val api: OpenCodeGoApi,
    private val authStore: AuthStore,
    private val network: UsageNetwork,
    private val installIdProvider: () -> String,
) {
    private val _credentials = MutableStateFlow(
        authStore.loadAll().values
            .filterIsInstance<OpenCodeGoCredential>()
            .associateBy { it.id },
    )
    val credentials: StateFlow<Map<AccountId, OpenCodeGoCredential>> = _credentials.asStateFlow()

    fun currentCredentials(): Collection<OpenCodeGoCredential> = _credentials.value.values

    fun currentCredential(accountId: AccountId): OpenCodeGoCredential? = _credentials.value[accountId]

    /** Validates the key against the usage endpoint before saving it encrypted on device. */
    suspend fun connect(apiKey: String): VerifiedAccount {
        val key = apiKey.trim()
        if (key.isEmpty()) throw OpenCodeGoApiException("Enter an API key.")
        network.blockReason()?.let { throw OpenCodeGoApiException(it.message) }
        val usage = when (val result = api.fetchUsage(key, installIdProvider())) {
            is UsageFetchResult.Success -> try {
                OpenCodeGoUsageParser.parse(result.body, System.currentTimeMillis())
            } catch (_: UsageParseException) {
                throw OpenCodeGoApiException("OpenCode Go returned an unexpected usage response.")
            }
            is UsageFetchResult.Unauthorized -> {
                val detail = result.message?.takeUnless { it.equals("Unauthorized", ignoreCase = true) }
                val message = detail ?: when (result.status) {
                    403 -> "OpenCode Go subscription required on this account."
                    else -> "OpenCode Go rejected this API key. Check that it is correct and active."
                }
                throw OpenCodeGoApiException(message, result.status)
            }
            is UsageFetchResult.HttpError -> throw OpenCodeGoApiException(
                "Could not verify the API key (HTTP ${result.status}).",
                result.status,
            )
        }
        _credentials.value.values.firstOrNull { it.apiKey == key }?.let { return VerifiedAccount(it.id, usage) }
        val credential = OpenCodeGoCredential(id = AccountId.new(), apiKey = key)
        authStore.save(credential)
        _credentials.value = _credentials.value + (credential.id to credential)
        return VerifiedAccount(credential.id, usage)
    }

    fun signOut(accountId: AccountId) {
        authStore.clear(accountId)
        _credentials.value = _credentials.value - accountId
    }
}
