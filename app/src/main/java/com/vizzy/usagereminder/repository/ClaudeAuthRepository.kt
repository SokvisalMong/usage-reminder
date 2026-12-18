package com.vizzy.usagereminder.repository

import com.vizzy.usagereminder.data.AccountId
import com.vizzy.usagereminder.data.AuthStore
import com.vizzy.usagereminder.data.ClaudeCredential
import com.vizzy.usagereminder.network.ClaudeApi
import com.vizzy.usagereminder.network.ClaudeApiException
import com.vizzy.usagereminder.network.ClaudeOAuthFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Manages Claude (Pro/Max) OAuth logins, encrypted credential storage, and token refresh. */
class ClaudeAuthRepository(
    private val api: ClaudeApi,
    private val authStore: AuthStore,
) {
    private val refreshMutex = Mutex()
    private val _credentials = MutableStateFlow(
        authStore.loadAll().values
            .filterIsInstance<ClaudeCredential>()
            .associateBy { it.id },
    )
    val credentials: StateFlow<Map<AccountId, ClaudeCredential>> = _credentials.asStateFlow()

    fun currentCredentials(): Collection<ClaudeCredential> = _credentials.value.values

    fun currentCredential(accountId: AccountId): ClaudeCredential? = _credentials.value[accountId]

    fun signOut(accountId: AccountId) {
        authStore.clear(accountId)
        _credentials.value = _credentials.value - accountId
    }

    /** Starts the authorization-code + PKCE login and its loopback callback listener. */
    suspend fun beginSignIn(): ClaudeOAuthFlow = withContext(Dispatchers.IO) { ClaudeOAuthFlow.start() }

    suspend fun completeSignIn(flow: ClaudeOAuthFlow, code: String): ClaudeCredential {
        val tokens = api.exchangeCode(
            code = code,
            state = flow.state,
            redirectUri = flow.redirectUri,
            codeVerifier = flow.codeVerifier,
        )
        val refreshToken = tokens.refreshToken
            ?: throw ClaudeApiException("Sign-in response did not include a refresh token.")
        val bootstrap = if (
            tokens.accountId == null || tokens.email == null || tokens.organizationId == null
        ) {
            api.fetchBootstrapIdentity(tokens.accessToken)
        } else {
            null
        }
        val accountId = tokens.accountId ?: bootstrap?.accountId
        val email = tokens.email ?: bootstrap?.email
        val organizationId = tokens.organizationId ?: bootstrap?.organizationId
        val organizationName = tokens.organizationName ?: bootstrap?.organizationName

        // Re-authenticating an already connected account updates it in place. Anthropic tokens are
        // organization-scoped, so the same account id on another organization stays separate.
        val existing = _credentials.value.values.firstOrNull { credential ->
            val sameAccount = when {
                accountId != null -> credential.accountId == accountId ||
                    (credential.accountId == null && email != null && credential.email == email)

                email != null -> credential.accountId == null && credential.email == email
                else -> false
            }
            val sameOrganization = organizationId == null ||
                credential.organizationId == null ||
                credential.organizationId == organizationId
            sameAccount && sameOrganization
        }
        val now = System.currentTimeMillis()
        val credential = ClaudeCredential(
            id = existing?.id ?: AccountId.new(),
            accessToken = tokens.accessToken,
            refreshToken = refreshToken,
            expiresAtMs = now + tokens.expiresInSeconds * 1000L,
            accountId = accountId,
            email = email,
            organizationId = organizationId ?: existing?.organizationId,
            organizationName = organizationName ?: existing?.organizationName,
            planType = existing?.planType,
            scope = tokens.scope,
            refreshExpiresAtMs = tokens.refreshExpiresInSeconds?.let { now + it * 1000L },
        )
        persist(credential)
        return credential
    }

    /**
     * Returns a usable credential, refreshing within five minutes of expiry or when
     * [forceRefresh] is set. Throws [SessionExpiredException] when the grant is dead; transient
     * failures propagate and keep the stored credential.
     */
    suspend fun getValidAccessToken(
        accountId: AccountId,
        forceRefresh: Boolean = false,
    ): ClaudeCredential {
        val current = _credentials.value[accountId] ?: throw SessionExpiredException(EXPIRED_MESSAGE)
        val now = System.currentTimeMillis()
        if (!forceRefresh && now < current.expiresAtMs - REFRESH_SKEW_MS) return current

        return refreshMutex.withLock {
            val latest = _credentials.value[accountId] ?: throw SessionExpiredException(EXPIRED_MESSAGE)
            val nowInside = System.currentTimeMillis()
            if (!forceRefresh && nowInside < latest.expiresAtMs - REFRESH_SKEW_MS) {
                return@withLock latest
            }
            if (latest.refreshExpiresAtMs != null && nowInside >= latest.refreshExpiresAtMs) {
                signOut(accountId)
                throw SessionExpiredException(EXPIRED_MESSAGE)
            }
            if (latest.refreshToken.isBlank()) {
                signOut(accountId)
                throw SessionExpiredException(EXPIRED_MESSAGE)
            }
            val tokens = try {
                api.refreshToken(latest.refreshToken)
            } catch (e: ClaudeApiException) {
                if (e.isDeadGrant()) {
                    signOut(accountId)
                    throw SessionExpiredException(EXPIRED_MESSAGE)
                }
                throw e
            }
            val refreshedAt = System.currentTimeMillis()
            val reportedRefreshEnd = tokens.refreshExpiresInSeconds?.let { refreshedAt + it * 1000L }
            val updated = latest.copy(
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken ?: latest.refreshToken,
                expiresAtMs = refreshedAt + tokens.expiresInSeconds * 1000L,
                accountId = tokens.accountId ?: latest.accountId,
                email = tokens.email ?: latest.email,
                // The organization is fixed at login; refresh responses must not re-key the grant.
                scope = tokens.scope ?: latest.scope,
                // A login-stated grant end never appears from a refresh alone and can only shorten.
                refreshExpiresAtMs = when {
                    latest.refreshExpiresAtMs == null -> null
                    reportedRefreshEnd == null -> latest.refreshExpiresAtMs
                    else -> minOf(latest.refreshExpiresAtMs, reportedRefreshEnd)
                },
            )
            persist(updated)
            updated
        }
    }

    fun updatePlanType(accountId: AccountId, planType: String?) {
        val current = _credentials.value[accountId] ?: return
        val normalized = planType?.trim()?.ifBlank { null } ?: return
        if (current.planType == normalized) return
        persist(current.copy(planType = normalized))
    }

    private fun persist(credential: ClaudeCredential) {
        authStore.save(credential)
        _credentials.value = _credentials.value + (credential.id to credential)
    }

    companion object {
        const val REFRESH_SKEW_MS = 300_000L
        const val CLAUDE_SESSION_EXPIRED_MESSAGE = "Your Claude session has expired. Please sign in again."
        private const val EXPIRED_MESSAGE = CLAUDE_SESSION_EXPIRED_MESSAGE
    }
}
