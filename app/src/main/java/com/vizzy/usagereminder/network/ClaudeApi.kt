package com.vizzy.usagereminder.network

import com.vizzy.usagereminder.data.ClaudeUsageParser
import com.vizzy.usagereminder.data.numberOrNull
import com.vizzy.usagereminder.data.optStringOrNull
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class ClaudeApiException(
    message: String,
    val statusCode: Int? = null,
    val errorCode: String? = null,
    val errorDescription: String? = null,
) : IOException(message) {
    /**
     * Anthropic ends a login grant only on `invalid_grant`; an account hold reports the same
     * code but can be appealed, so it keeps the stored credential.
     */
    fun isDeadGrant(): Boolean =
        (statusCode == 400 || statusCode == 401) &&
            errorCode == "invalid_grant" &&
            errorDescription != "account_on_hold"
}

data class ClaudeTokenResponse(
    val accessToken: String,
    val refreshToken: String?,
    val expiresInSeconds: Long,
    val refreshExpiresInSeconds: Long?,
    val accountId: String?,
    val email: String?,
    val organizationId: String?,
    val organizationName: String?,
    val scope: String?,
)

data class ClaudeIdentity(
    val accountId: String? = null,
    val email: String? = null,
    val organizationId: String? = null,
    val organizationName: String? = null,
)

class ClaudeApi(
    private val client: OkHttpClient = CodexApi.defaultClient(),
) {
    suspend fun exchangeCode(
        code: String,
        state: String,
        redirectUri: String,
        codeVerifier: String,
    ): ClaudeTokenResponse {
        val body = JSONObject()
            .put("grant_type", "authorization_code")
            .put("client_id", ClaudeOAuth.CLIENT_ID)
            .put("code", code)
            .put("redirect_uri", redirectUri)
            .put("code_verifier", codeVerifier)
            .put("state", state)
            .toString()
        val request = Request.Builder()
            .url(ClaudeOAuth.TOKEN_URL)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestToken(request, "Sign-in failed")
    }

    /**
     * Claude Code renews its grant at platform.claude.com through axios. A grant issued before
     * one of the requested scopes existed is refused whole with `invalid_scope`, so retry once
     * without `scope` and let the server reissue the scopes it already holds.
     */
    suspend fun refreshToken(refreshToken: String): ClaudeTokenResponse {
        return try {
            requestRefresh(refreshToken, ClaudeOAuth.REFRESH_SCOPES)
        } catch (e: ClaudeApiException) {
            if (e.statusCode == 400 && e.errorCode == "invalid_scope") {
                requestRefresh(refreshToken, scope = null)
            } else {
                throw e
            }
        }
    }

    suspend fun fetchUsage(accessToken: String): UsageFetchResult {
        val request = Request.Builder()
            .url(ClaudeOAuth.USAGE_URL)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json")
            .header("anthropic-beta", ClaudeOAuth.OAUTH_BETA)
            .header("User-Agent", ClaudeOAuth.USER_AGENT)
            .get()
            .build()
        client.newCall(request).await().use { response ->
            val text = response.body.string()
            return when {
                response.isSuccessful -> UsageFetchResult.Success(text)
                response.code == 401 || response.code == 403 -> UsageFetchResult.Unauthorized(response.code)
                else -> UsageFetchResult.HttpError(response.code)
            }
        }
    }

    /**
     * Fetches the subscription plan label (`Pro`, `Max 5x`, ...) from `/api/oauth/profile`.
     * Optional metadata: failures return null so a usage report can still be applied.
     */
    suspend fun fetchProfilePlan(accessToken: String): String? {
        return try {
            val request = Request.Builder()
                .url(ClaudeOAuth.PROFILE_URL)
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json")
                .header("anthropic-beta", ClaudeOAuth.OAUTH_BETA)
                .header("User-Agent", ClaudeOAuth.USER_AGENT)
                .get()
                .build()
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) return null
                val json = parseJson(response.body.string()) ?: return null
                ClaudeUsageParser.profilePlan(json)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Recovers account and organization identity from Claude Code's CLI bootstrap when the
     * token response omitted it. Best-effort, matching the reference login hook.
     */
    suspend fun fetchBootstrapIdentity(accessToken: String): ClaudeIdentity? {
        return try {
            val url =
                "${ClaudeOAuth.BOOTSTRAP_URL}?entrypoint=cli&model=${ClaudeOAuth.BOOTSTRAP_MODEL}"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json, text/plain, */*")
                .header("Content-Type", "application/json")
                .header("anthropic-beta", ClaudeOAuth.OAUTH_BETA)
                .header("User-Agent", ClaudeOAuth.BOOTSTRAP_USER_AGENT)
                .get()
                .build()
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) return null
                val json = parseJson(response.body.string()) ?: return null
                val account = json.optJSONObject("oauth_account") ?: return null
                ClaudeIdentity(
                    accountId = account.optStringOrNull("account_uuid"),
                    email = account.optStringOrNull("account_email"),
                    organizationId = account.optStringOrNull("organization_uuid"),
                    organizationName = account.optStringOrNull("organization_name"),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun requestRefresh(refreshToken: String, scope: String?): ClaudeTokenResponse {
        val body = JSONObject().apply {
            put("grant_type", "refresh_token")
            put("refresh_token", refreshToken)
            put("client_id", ClaudeOAuth.CLIENT_ID)
            if (scope != null) put("scope", scope)
        }.toString()
        val request = Request.Builder()
            .url(ClaudeOAuth.REFRESH_URL)
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", ClaudeOAuth.REFRESH_USER_AGENT)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestToken(request, "Session refresh failed")
    }

    private suspend fun requestToken(request: Request, label: String): ClaudeTokenResponse {
        client.newCall(request).await().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw oauthError(label, response.code, text)
            val json = parseJson(text) ?: throw ClaudeApiException("$label: unexpected token response.")
            return parseTokenResponse(json, label)
        }
    }

    private fun parseTokenResponse(json: JSONObject, label: String): ClaudeTokenResponse {
        val accessToken = json.optStringOrNull("access_token")
            ?: throw ClaudeApiException("$label: token response was missing an access token.")
        val expiresIn = json.numberOrNull("expires_in")?.toLong()?.takeIf { it > 0 } ?: 3600L
        val refreshExpiresIn = json.numberOrNull("refresh_token_expires_in")?.toLong()?.takeIf { it > 0 }
        val account = json.optJSONObject("account")
        val organization = json.optJSONObject("organization")
        return ClaudeTokenResponse(
            accessToken = accessToken,
            refreshToken = json.optStringOrNull("refresh_token"),
            expiresInSeconds = expiresIn,
            refreshExpiresInSeconds = refreshExpiresIn,
            accountId = account?.optStringOrNull("uuid"),
            email = account?.optStringOrNull("email_address"),
            organizationId = organization?.optStringOrNull("uuid"),
            organizationName = organization?.optStringOrNull("name"),
            scope = json.optStringOrNull("scope"),
        )
    }

    private fun oauthError(label: String, status: Int, text: String): ClaudeApiException {
        val json = parseJson(text)
        val rawError = json?.opt("error")
        val code = when (rawError) {
            is String -> rawError.trim().ifBlank { null }
            is JSONObject -> rawError.optStringOrNull("type")
            else -> null
        }
        val description = json?.optStringOrNull("error_description")
        val detail = description ?: code
        val message = if (detail != null) {
            "$label (HTTP $status): $detail"
        } else {
            "$label (HTTP $status)."
        }
        return ClaudeApiException(
            message = message,
            statusCode = status,
            errorCode = code,
            errorDescription = description,
        )
    }

    private fun parseJson(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (_: Exception) {
        null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
