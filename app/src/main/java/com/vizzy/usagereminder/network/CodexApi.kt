package com.vizzy.usagereminder.network

import com.vizzy.usagereminder.data.optStringOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object CodexOAuth {
    const val CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann"
    const val DEVICE_USERCODE_URL = "https://auth.openai.com/api/accounts/deviceauth/usercode"
    const val DEVICE_TOKEN_URL = "https://auth.openai.com/api/accounts/deviceauth/token"
    const val TOKEN_URL = "https://auth.openai.com/oauth/token"
    const val DEVICE_REDIRECT_URI = "https://auth.openai.com/deviceauth/callback"
    const val DEVICE_VERIFY_URL = "https://auth.openai.com/codex/device"
    const val USAGE_URL = "https://chatgpt.com/backend-api/wham/usage"
    const val USER_AGENT = "UsageReminder-Android/1.0"
}

class CodexApiException(message: String, val statusCode: Int? = null) : IOException(message)

data class DeviceCode(
    val deviceAuthId: String,
    val userCode: String,
    val intervalSeconds: Int,
    val expiresInSeconds: Long?,
)

sealed interface DevicePollResult {
    data object Pending : DevicePollResult
    data class Authorized(val authorizationCode: String, val codeVerifier: String) : DevicePollResult
}

data class TokenResponse(
    val accessToken: String,
    val refreshToken: String?,
    val idToken: String?,
    val expiresInSeconds: Long,
)

class CodexApi(
    private val client: OkHttpClient = defaultClient(),
) {
    suspend fun requestDeviceCode(): DeviceCode {
        val payload = JSONObject().put("client_id", CodexOAuth.CLIENT_ID).toString()
        val request = Request.Builder()
            .url(CodexOAuth.DEVICE_USERCODE_URL)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(request).await().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {
                throw CodexApiException("Could not start sign-in (HTTP ${response.code}).", response.code)
            }
            val json = parseJson(text) ?: throw CodexApiException("Unexpected response while starting sign-in.")
            val deviceAuthId = json.optStringOrNull("device_auth_id")
                ?: throw CodexApiException("Sign-in response was missing the device code id.")
            val userCode = json.optStringOrNull("user_code")
                ?: throw CodexApiException("Sign-in response was missing the user code.")
            val interval = when (val raw = json.opt("interval")) {
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                else -> null
            }?.coerceIn(1, 30) ?: 5
            val expiresIn = when (val raw = json.opt("expires_in")) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull()
                else -> null
            }?.takeIf { it > 0 }
            return DeviceCode(
                deviceAuthId = deviceAuthId,
                userCode = userCode,
                intervalSeconds = interval,
                expiresInSeconds = expiresIn,
            )
        }
    }

    suspend fun pollDeviceToken(deviceAuthId: String, userCode: String): DevicePollResult {
        val payload = JSONObject()
            .put("device_auth_id", deviceAuthId)
            .put("user_code", userCode)
            .toString()
        val request = Request.Builder()
            .url(CodexOAuth.DEVICE_TOKEN_URL)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(request).await().use { response ->
            val text = response.body.string()
            if (response.code == 403 || response.code == 404) return DevicePollResult.Pending
            if (response.code == 400 && text.contains("authorization_pending", ignoreCase = true)) {
                return DevicePollResult.Pending
            }
            if (!response.isSuccessful) {
                throw CodexApiException("Sign-in failed while waiting for authorization (HTTP ${response.code}).", response.code)
            }
            val json = parseJson(text) ?: return DevicePollResult.Pending
            val code = json.optStringOrNull("authorization_code") ?: return DevicePollResult.Pending
            val verifier = json.optStringOrNull("code_verifier") ?: return DevicePollResult.Pending
            return DevicePollResult.Authorized(code, verifier)
        }
    }

    suspend fun exchangeCode(authorizationCode: String, codeVerifier: String): TokenResponse {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", CodexOAuth.CLIENT_ID)
            .add("code", authorizationCode)
            .add("code_verifier", codeVerifier)
            .add("redirect_uri", CodexOAuth.DEVICE_REDIRECT_URI)
            .build()
        return requestToken(form, "Sign-in failed")
    }

    suspend fun refreshToken(refreshToken: String, refreshReason: String): TokenResponse {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", CodexOAuth.CLIENT_ID)
            .add("refresh_reason", refreshReason)
            .build()
        return requestToken(form, "Session refresh failed")
    }

    suspend fun fetchUsage(accessToken: String, accountId: String?): UsageFetchResult {
        val builder = Request.Builder()
            .url(CodexOAuth.USAGE_URL)
            .header("Authorization", "Bearer $accessToken")
            .header("User-Agent", CodexOAuth.USER_AGENT)
            .header("Accept", "application/json")
        if (!accountId.isNullOrBlank()) {
            builder.header("ChatGPT-Account-Id", accountId)
        }
        client.newCall(builder.build()).await().use { response ->
            val text = response.body.string()
            return when {
                response.isSuccessful -> UsageFetchResult.Success(text)
                response.code == 401 || response.code == 403 -> UsageFetchResult.Unauthorized(response.code)
                else -> UsageFetchResult.HttpError(response.code)
            }
        }
    }

    private suspend fun requestToken(form: FormBody, label: String): TokenResponse {
        val request = Request.Builder()
            .url(CodexOAuth.TOKEN_URL)
            .post(form)
            .build()
        client.newCall(request).await().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {
                throw CodexApiException("$label (HTTP ${response.code}).", response.code)
            }
            val json = parseJson(text) ?: throw CodexApiException("$label: unexpected token response.")
            val accessToken = json.optStringOrNull("access_token")
                ?: throw CodexApiException("$label: token response was missing an access token.")
            val expiresIn = when (val raw = json.opt("expires_in")) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull()
                else -> null
            } ?: 3600L
            return TokenResponse(
                accessToken = accessToken,
                refreshToken = json.optStringOrNull("refresh_token"),
                idToken = json.optStringOrNull("id_token"),
                expiresInSeconds = expiresIn.coerceAtLeast(60L),
            )
        }
    }

    private fun parseJson(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (_: Exception) {
        null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
