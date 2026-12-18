package com.vizzy.usagereminder.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.UnsupportedEncodingException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Claude OAuth (Claude Pro/Max) constants aligned with oh-my-pi's Anthropic auth rule:
 * authorization-code grant with PKCE S256, a loopback redirect, and a separate refresh
 * endpoint that Claude Code calls through axios.
 */
object ClaudeOAuth {
    const val CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e"
    const val AUTHORIZE_URL = "https://claude.ai/oauth/authorize"
    const val TOKEN_URL = "https://api.anthropic.com/v1/oauth/token"
    const val REFRESH_URL = "https://platform.claude.com/v1/oauth/token"
    const val PROFILE_URL = "https://api.anthropic.com/api/oauth/profile"
    const val USAGE_URL = "https://api.anthropic.com/api/oauth/usage"
    const val BOOTSTRAP_URL = "https://api.anthropic.com/api/claude_cli/bootstrap"
    const val BOOTSTRAP_MODEL = "claude-opus-4-8"
    const val CALLBACK_PORT = 54545
    const val CALLBACK_PATH = "/callback"
    const val CALLBACK_HOST = "localhost"
    const val SCOPES =
        "org:create_api_key user:profile user:inference user:sessions:claude_code " +
            "user:mcp_servers user:file_upload"
    const val REFRESH_SCOPES =
        "user:profile user:inference user:sessions:claude_code user:mcp_servers " +
            "user:file_upload user:plugins"
    const val OAUTH_BETA = "oauth-2025-04-20"
    const val CLAUDE_CODE_VERSION = "2.1.336"
    const val USER_AGENT = "claude-cli/$CLAUDE_CODE_VERSION (external, cli)"
    const val BOOTSTRAP_USER_AGENT = "claude-code/$CLAUDE_CODE_VERSION"
    const val REFRESH_USER_AGENT = "axios/1.15.2"
    const val CALLBACK_TIMEOUT_MS = 300_000L

    data class Pkce(val verifier: String, val challenge: String)

    fun generateState(): String = randomBase64Url(32)

    fun generatePkce(): Pkce {
        val verifier = randomBase64Url(96)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Pkce(
            verifier = verifier,
            challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest),
        )
    }

    fun buildAuthorizeUrl(redirectUri: String, state: String, codeChallenge: String): String {
        val params = listOf(
            "client_id" to CLIENT_ID,
            "response_type" to "code",
            "redirect_uri" to redirectUri,
            "scope" to SCOPES,
            "code_challenge" to codeChallenge,
            "code_challenge_method" to "S256",
            "state" to state,
            "code" to "true",
        )
        val query = params.joinToString("&") { (key, value) -> "$key=${urlEncode(value)}" }
        return "$AUTHORIZE_URL?$query"
    }

    private fun randomBase64Url(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun urlEncode(value: String): String = try {
        URLEncoder.encode(value, "UTF-8")
    } catch (_: UnsupportedEncodingException) {
        value
    }
}

/**
 * One in-flight Claude login: the authorization URL to open in a browser plus a race between
 * the loopback redirect listener and manual code/redirect-URL paste. [cancel] closes the listener.
 */
class ClaudeOAuthFlow private constructor(
    val authUrl: String,
    val redirectUri: String,
    val state: String,
    internal val codeVerifier: String,
    private val callbackServer: LoopbackOAuthCallbackServer?,
    private val deferred: CompletableDeferred<OAuthCallbackInput>,
    private val delivered: AtomicBoolean,
) {
    suspend fun awaitCode(timeoutMs: Long = ClaudeOAuth.CALLBACK_TIMEOUT_MS): String {
        val input = withTimeoutOrNull(timeoutMs) { deferred.await() }
            ?: throw ClaudeApiException("The sign-in timed out. Please try again.")
        if (!input.error.isNullOrBlank()) {
            val detail = input.errorDescription?.takeIf { it.isNotBlank() } ?: input.error
            throw ClaudeApiException("Authorization failed: $detail")
        }
        return input.code?.takeIf { it.isNotBlank() }
            ?: throw ClaudeApiException("Authorization response was missing its code.")
    }

    /**
     * Accepts a pasted redirect URL, query string, raw code, or `code#state`. Returns a
     * user-facing error message when the input cannot be used, or null once it is accepted.
     */
    fun submitManualInput(raw: String): String? {
        if (deferred.isCompleted) return null
        val parsed = OAuthCallbackParser.parse(raw)
        if (!parsed.error.isNullOrBlank()) {
            if (parsed.state.isNullOrBlank() || parsed.state != state) {
                return "That response does not match this sign-in attempt. Start again and copy the new URL."
            }
            if (delivered.compareAndSet(false, true)) deferred.complete(parsed)
            return null
        }
        val code = parsed.code?.trim().orEmpty()
        if (code.isEmpty()) return "Paste the full redirect URL or the authorization code."
        if (!parsed.state.isNullOrBlank() && parsed.state != state) {
            return "That response does not match this sign-in attempt. Copy the full URL from the browser and try again."
        }
        if (delivered.compareAndSet(false, true)) deferred.complete(parsed.copy(code = code))
        return null
    }

    fun cancel() {
        callbackServer?.close()
        deferred.cancel()
    }

    companion object {
        fun start(preferredPort: Int = ClaudeOAuth.CALLBACK_PORT): ClaudeOAuthFlow {
            val state = ClaudeOAuth.generateState()
            val deferred = CompletableDeferred<OAuthCallbackInput>()
            val delivered = AtomicBoolean(false)
            val server = try {
                LoopbackOAuthCallbackServer.start(
                    preferredPort = preferredPort,
                    callbackPath = ClaudeOAuth.CALLBACK_PATH,
                    expectedState = state,
                ) { input ->
                    if (delivered.compareAndSet(false, true)) deferred.complete(input)
                }
            } catch (_: Exception) {
                null
            }
            val redirectUri = server?.redirectUri
                ?: "http://${ClaudeOAuth.CALLBACK_HOST}:$preferredPort${ClaudeOAuth.CALLBACK_PATH}"
            val pkce = ClaudeOAuth.generatePkce()
            val authUrl = ClaudeOAuth.buildAuthorizeUrl(redirectUri, state, pkce.challenge)
            return ClaudeOAuthFlow(
                authUrl = authUrl,
                redirectUri = redirectUri,
                state = state,
                codeVerifier = pkce.verifier,
                callbackServer = server,
                deferred = deferred,
                delivered = delivered,
            )
        }
    }
}
