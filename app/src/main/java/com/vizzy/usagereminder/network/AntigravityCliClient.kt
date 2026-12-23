package com.vizzy.usagereminder.network

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

sealed interface TermuxCommandResult {
    data class Completed(
        val stdout: String,
        val stderr: String,
        val exitCode: Int,
    ) : TermuxCommandResult

    data class Failed(
        val message: String,
        val transient: Boolean,
    ) : TermuxCommandResult
}

sealed interface AntigravityCliOutcome {
    data class Usage(val stdout: String) : AntigravityCliOutcome
    data class Unavailable(val message: String, val transient: Boolean) : AntigravityCliOutcome
}

/**
 * Runs the official Antigravity CLI inside Termux through Termux's exported RUN_COMMAND
 * service. Credentials remain inside Termux; this client only invokes `agy usage --json` and
 * `agy login --status` and reads their command output.
 */
class AntigravityCliClient(context: Context) {
    private val appContext = context.applicationContext

    suspend fun fetchUsage(): AntigravityCliOutcome {
        val result = runAgyCommand(arrayOf("usage", "--json"), USAGE_TIMEOUT_MS)
        return when (result) {
            is TermuxCommandResult.Failed -> AntigravityCliOutcome.Unavailable(result.message, result.transient)
            is TermuxCommandResult.Completed -> {
                if (result.exitCode == 0) {
                    AntigravityCliOutcome.Usage(result.stdout)
                } else {
                    classifyFailure(result)
                }
            }
        }
    }

    /** Best-effort account email from `agy login --status`; null when unavailable. */
    suspend fun loginStatusEmail(): String? {
        val result = runAgyCommand(arrayOf("login", "--status"), STATUS_TIMEOUT_MS)
        if (result !is TermuxCommandResult.Completed || result.exitCode != 0) return null
        val combined = listOf(result.stdout, result.stderr).filter { it.isNotBlank() }.joinToString("\n")
        return EMAIL_REGEX.find(combined)?.value
    }

    private suspend fun runAgyCommand(args: Array<String>, timeoutMs: Long): TermuxCommandResult {
        if (!isTermuxInstalled(appContext)) {
            return TermuxCommandResult.Failed(
                message = "Termux isn't installed or is missing the RUN_COMMAND feature. Open F-Droid or GitHub releases and install the latest Termux, then retry.",
                transient = false,
            )
        }
        if (!hasRunCommandPermission(appContext)) {
            return TermuxCommandResult.Failed(
                message = "Usage Reminder doesn't have the Termux RUN_COMMAND permission. Open the Google Antigravity connect screen, grant RUN_COMMAND permission in Step 4, then retry.",
                transient = false,
            )
        }
        return runTermuxScript(buildShellScript(args), timeoutMs)
    }

    private suspend fun runTermuxScript(script: String, timeoutMs: Long): TermuxCommandResult =
        withContext(Dispatchers.IO) {
            val requestId = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<TermuxCommandResult>()
            pending[requestId] = deferred

            val requestCode = requestCodeCounter.incrementAndGet()
            val resultIntent = Intent(appContext, AntigravityResultReceiver::class.java).apply {
                action = AntigravityResultReceiver.ACTION_RESULT
                putExtra(AntigravityResultReceiver.EXTRA_REQUEST_ID, requestId)
            }
            val mutability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val resultPendingIntent = PendingIntent.getBroadcast(
                appContext,
                requestCode,
                resultIntent,
                PendingIntent.FLAG_ONE_SHOT or mutability,
            ) ?: run {
                pending.remove(requestId)
                return@withContext TermuxCommandResult.Failed(
                    message = "Couldn't prepare a Termux result callback.",
                    transient = true,
                )
            }

            val commandIntent = Intent().apply {
                setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
                action = TERMUX_ACTION_RUN_COMMAND
                putExtra(TERMUX_EXTRA_COMMAND_PATH, TERMUX_BASH)
                putExtra(TERMUX_EXTRA_ARGUMENTS, arrayOf("-c", script))
                putExtra(TERMUX_EXTRA_WORKDIR, TERMUX_HOME)
                putExtra(TERMUX_EXTRA_BACKGROUND, true)
                putExtra(TERMUX_EXTRA_COMMAND_LABEL, "Usage Reminder quota check")
                putExtra(TERMUX_EXTRA_PENDING_INTENT, resultPendingIntent)
            }

            val refused: TermuxCommandResult? = try {
                val started = appContext.startForegroundService(commandIntent)
                if (started == null) {
                    TermuxCommandResult.Failed(
                        message = "Termux didn't accept the command request. Make sure Termux is installed and not disabled.",
                        transient = false,
                    )
                } else {
                    null
                }
            } catch (_: SecurityException) {
                TermuxCommandResult.Failed(
                    message = "Termux rejected the command request. Check that Usage Reminder has the RUN_COMMAND permission in Android app settings.",
                    transient = false,
                )
            } catch (_: IllegalStateException) {
                TermuxCommandResult.Failed(
                    message = "Android blocked launching Termux in the background. Open Termux once and set its battery usage to Unrestricted, then try again.",
                    transient = false,
                )
            } catch (e: Exception) {
                TermuxCommandResult.Failed(
                    message = "Couldn't start Termux: ${e.message ?: "unknown error"}",
                    transient = false,
                )
            }

            if (refused != null) {
                pending.remove(requestId)
                runCatching { resultPendingIntent.cancel() }
                return@withContext refused
            }

            try {
                withTimeoutOrNull(timeoutMs) { deferred.await() } ?: run {
                    TermuxCommandResult.Failed(
                        message = "Termux didn't respond in time. Open Termux once, make sure it isn't force-stopped, and allow it to run in the background.",
                        transient = true,
                    )
                }
            } finally {
                pending.remove(requestId)
                runCatching { resultPendingIntent.cancel() }
            }
        }

    private fun buildShellScript(args: Array<String>): String {
        val command = args.joinToString(" ") { arg -> "'" + arg.replace("'", "'\\''") + "'" }
        return listOf(
            "AGY=\"/data/data/com.termux/files/home/.local/bin/agy\"",
            "if [ ! -x \"\$AGY\" ]; then AGY=\"/data/data/com.termux/files/usr/bin/agy\"; fi",
            "if [ ! -x \"\$AGY\" ]; then AGY=\"\$(command -v agy 2>/dev/null)\"; fi",
            "if [ -z \"\$AGY\" ]; then echo \"Usage Reminder: Antigravity CLI (agy) is not installed. Run the official installer in Termux.\" >&2; exit 127; fi",
            "exec \"\$AGY\" $command",
        ).joinToString("\n")
    }

    private fun classifyFailure(result: TermuxCommandResult.Completed): AntigravityCliOutcome.Unavailable {
        val combined = listOf(result.stderr, result.stdout).filter { it.isNotBlank() }.joinToString("\n")
        val lower = combined.lowercase(Locale.US)
        return when {
            result.exitCode == 127 ||
                "agy) is not installed" in lower ||
                "command not found" in lower -> AntigravityCliOutcome.Unavailable(
                message = "The Antigravity CLI (agy) isn't installed in Termux. Run the install command in the setup steps, then try again.",
                transient = false,
            )

            "sign in" in lower ||
                "signed in" in lower ||
                "login" in lower ||
                "log in" in lower ||
                "logged in" in lower ||
                "unauthenticated" in lower ||
                "not authenticated" in lower ||
                "invalid_grant" in lower -> AntigravityCliOutcome.Unavailable(
                message = "The Antigravity CLI isn't signed in. In Termux, run `agy login --no-browser`, then try again.",
                transient = false,
            )

            "network" in lower ||
                "connection" in lower ||
                "timeout" in lower ||
                "timed out" in lower ||
                "no such host" in lower ||
                "dns" in lower ||
                "unreachable" in lower ||
                "deadline" in lower -> AntigravityCliOutcome.Unavailable(
                message = "Antigravity CLI couldn't reach Google. Will retry automatically.",
                transient = true,
            )

            else -> {
                val detail = firstMeaningfulLine(result.stderr)
                val suffix = if (detail.isNullOrBlank()) "" else " $detail"
                AntigravityCliOutcome.Unavailable(
                    message = "Antigravity CLI failed with exit code ${result.exitCode}.$suffix",
                    transient = true,
                )
            }
        }
    }

    private fun firstMeaningfulLine(text: String): String? =
        text.lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                line.isNotEmpty() &&
                    !line.startsWith("ERROR: logging before google.Init") &&
                    !GLOG_LINE_REGEX.matches(line)
            }
            ?.take(180)

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"

        private const val TERMUX_ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        private const val TERMUX_EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        private const val TERMUX_EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        private const val TERMUX_EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        private const val TERMUX_EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        private const val TERMUX_EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
        private const val TERMUX_EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
        private const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
        private const val TERMUX_HOME = "/data/data/com.termux/files/home"
        private const val USAGE_TIMEOUT_MS = 30_000L
        private const val STATUS_TIMEOUT_MS = 15_000L
        private val EMAIL_REGEX = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        private val GLOG_LINE_REGEX = Regex("^[IWEF]\\d{4} .*")
        private val pending = ConcurrentHashMap<String, CompletableDeferred<TermuxCommandResult>>()
        private val requestCodeCounter = AtomicInteger((System.currentTimeMillis() and 0x3FFF0000).toInt())

        fun isTermuxInstalled(context: Context): Boolean = try {
            val pm = context.packageManager
            pm.getPackageInfo(TERMUX_PACKAGE, 0)
            pm.getPermissionInfo(PERMISSION_RUN_COMMAND, 0)
            @Suppress("DEPRECATION")
            val service = pm.getServiceInfo(ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE), 0)
            service.exported && service.permission == PERMISSION_RUN_COMMAND
        } catch (_: Exception) {
            false
        }

        fun hasRunCommandPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, PERMISSION_RUN_COMMAND) == PackageManager.PERMISSION_GRANTED

        internal fun completeRequest(requestId: String, result: TermuxCommandResult) {
            pending.remove(requestId)?.complete(result)
        }
    }
}
