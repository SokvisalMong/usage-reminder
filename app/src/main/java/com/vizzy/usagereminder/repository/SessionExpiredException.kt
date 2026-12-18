package com.vizzy.usagereminder.repository

import java.io.IOException

/** Raised when a stored OAuth grant can no longer be refreshed and requires signing in again. */
class SessionExpiredException(
    message: String = "Your session has expired. Please sign in again.",
) : IOException(message)
