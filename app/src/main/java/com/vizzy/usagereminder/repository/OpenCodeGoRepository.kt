package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.data.AuthStore
import com.vizzy.usagereminder.data.OpenCodeGoCredential
import com.vizzy.usagereminder.data.OpenCodeGoUsageParser
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.UsageParseException
import com.vizzy.usagereminder.network.OpenCodeGoApi
import com.vizzy.usagereminder.network.UsageFetchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

class OpenCodeGoApiException(message: String, val statusCode: Int? = null) : IOException(message)

/** Manages the OpenCode Go API key: validates it against the usage endpoint, then stores it encrypted. */
class OpenCodeGoRepository(
    private val api: OpenCodeGoApi,
    private val authStore: AuthStore,
    private val installIdProvider: () -> String,
) {
    private val _credential = MutableStateFlow(authStore.load(Provider.OPENCODE_GO) as? OpenCodeGoCredential)
    val credential: StateFlow<OpenCodeGoCredential?> = _credential.asStateFlow()

    fun currentCredential(): OpenCodeGoCredential? = _credential.value

    /** Validates the key against the usage endpoint before saving it encrypted on device. */
    suspend fun connect(apiKey: String): OpenCodeGoCredential {
        val key = apiKey.trim()
        if (key.isEmpty()) throw OpenCodeGoApiException("Enter an API key.")
        when (val result = api.fetchUsage(key, installIdProvider())) {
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
        val credential = OpenCodeGoCredential(key)
        authStore.save(credential)
        _credential.value = credential
        return credential
    }

    fun signOut() {
        authStore.clear(Provider.OPENCODE_GO)
        _credential.value = null
    }
}
