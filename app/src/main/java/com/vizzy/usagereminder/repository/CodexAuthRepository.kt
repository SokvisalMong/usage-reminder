package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.data.AuthStore
import com.vizzy.usagereminder.data.CodexCredential
import com.vizzy.usagereminder.data.Provider
import com.vizzy.usagereminder.data.TokenUtils
import com.vizzy.usagereminder.network.CodexApi
import com.vizzy.usagereminder.network.CodexApiException
import com.vizzy.usagereminder.network.DeviceCode
import com.vizzy.usagereminder.network.DevicePollResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

class SessionExpiredException : IOException("Your ChatGPT session has expired. Please sign in again.")

class CodexAuthRepository(
    private val api: CodexApi,
    private val authStore: AuthStore,
) {
    private val refreshMutex = Mutex()
    private val _credential = MutableStateFlow(authStore.load(Provider.CODEX) as? CodexCredential)
    val credential: StateFlow<CodexCredential?> = _credential.asStateFlow()

    fun currentCredential(): CodexCredential? = _credential.value

    fun signOut() {
        authStore.clear(Provider.CODEX)
        _credential.value = null
    }

    suspend fun requestDeviceCode(): DeviceCode = api.requestDeviceCode()

    suspend fun pollDeviceToken(deviceAuthId: String, userCode: String): DevicePollResult =
        api.pollDeviceToken(deviceAuthId, userCode)

    suspend fun completeSignIn(authorizationCode: String, codeVerifier: String): CodexCredential {
        val tokens = api.exchangeCode(authorizationCode, codeVerifier)
        val refreshToken = tokens.refreshToken
            ?: throw CodexApiException("Sign-in response did not include a refresh token.")
        val profile = TokenUtils.extractProfile(tokens.accessToken, tokens.idToken)
        if (profile.accountId == null && profile.email == null) {
            throw CodexApiException("Could not read account details from the sign-in response.")
        }
        val credential = CodexCredential(
            accessToken = tokens.accessToken,
            refreshToken = refreshToken,
            expiresAtMs = System.currentTimeMillis() + tokens.expiresInSeconds * 1000L,
            accountId = profile.accountId,
            email = profile.email,
            planType = profile.planType,
        )
        persist(credential)
        return credential
    }

    /**
     * Returns a usable credential, refreshing the access token when it is about to expire or
     * when [forceRefresh] is set. Throws [SessionExpiredException] when the refresh token is
     * rejected; transient network failures propagate as [IOException] and keep the credential.
     */
    suspend fun getValidAccessToken(
        forceRefresh: Boolean = false,
        refreshReason: String = REASON_PROACTIVE,
    ): CodexCredential {
        val current = _credential.value ?: throw SessionExpiredException()
        val now = System.currentTimeMillis()
        if (!forceRefresh && now < current.expiresAtMs - EXPIRY_SKEW_MS) return current

        return refreshMutex.withLock {
            val latest = _credential.value ?: throw SessionExpiredException()
            val nowInside = System.currentTimeMillis()
            if (!forceRefresh && nowInside < latest.expiresAtMs - EXPIRY_SKEW_MS) {
                return@withLock latest
            }
            val tokens = try {
                api.refreshToken(latest.refreshToken, refreshReason)
            } catch (e: CodexApiException) {
                if (e.statusCode == 400 || e.statusCode == 401 || e.statusCode == 403) {
                    signOut()
                    throw SessionExpiredException()
                }
                throw e
            }
            val profile = TokenUtils.extractProfile(tokens.accessToken, tokens.idToken)
            val updated = latest.copy(
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken ?: latest.refreshToken,
                expiresAtMs = System.currentTimeMillis() + tokens.expiresInSeconds * 1000L,
                accountId = profile.accountId ?: latest.accountId,
                email = profile.email ?: latest.email,
                planType = profile.planType ?: latest.planType,
            )
            persist(updated)
            updated
        }
    }

    fun updatePlanType(planType: String?) {
        val current = _credential.value ?: return
        val normalized = planType?.trim()?.lowercase()?.ifBlank { null } ?: return
        if (current.planType == normalized) return
        persist(current.copy(planType = normalized))
    }

    private fun persist(credential: CodexCredential) {
        authStore.save(credential)
        _credential.value = credential
    }

    companion object {
        const val EXPIRY_SKEW_MS = 60_000L
        const val REASON_PROACTIVE = "proactive_expiry"
        const val REASON_UNAUTHORIZED = "unauthorized_recovery"
    }
}
