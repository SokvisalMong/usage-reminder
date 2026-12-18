package com.vizzy.usagereminder.network

import com.vizzy.usagereminder.data.optStringOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object OpenCodeGo {
    const val USAGE_URL = "https://opencode.ai/zen/go/v1/usage"
    const val AUTH_URL = "https://opencode.ai/auth"
    const val USER_AGENT = "UsageReminder-Android/1.0"
}

/**
 * OpenCode Go usage API client. Uses an API key (Bearer token) and a stable session id
 * (`x-opencode-session`) the same way the OpenCode usage endpoint expects.
 */
class OpenCodeGoApi(
    private val client: OkHttpClient = CodexApi.defaultClient(),
) {
    suspend fun fetchUsage(apiKey: String, sessionId: String): UsageFetchResult {
        val request = Request.Builder()
            .url(OpenCodeGo.USAGE_URL)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .header("User-Agent", OpenCodeGo.USER_AGENT)
            .header("x-opencode-session", sessionId)
            .get()
            .build()
        client.newCall(request).await().use { response ->
            val text = response.body.string()
            return when {
                response.isSuccessful -> UsageFetchResult.Success(text)
                response.code == 401 || response.code == 403 -> UsageFetchResult.Unauthorized(
                    status = response.code,
                    message = parseErrorMessage(text),
                )
                else -> UsageFetchResult.HttpError(response.code)
            }
        }
    }

    private fun parseErrorMessage(text: String): String? = try {
        JSONObject(text).optJSONObject("error")?.optStringOrNull("message")
    } catch (_: Exception) {
        null
    }
}
