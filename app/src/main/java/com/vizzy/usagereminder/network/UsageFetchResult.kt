package com.vizzy.usagereminder.network

sealed interface UsageFetchResult {
    data class Success(val body: String) : UsageFetchResult
    data class Unauthorized(
        val status: Int? = null,
        val message: String? = null,
    ) : UsageFetchResult
    data class HttpError(val status: Int) : UsageFetchResult
}
