package com.vizzy.usagereminder.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives the result bundle Termux sends for a RUN_COMMAND issued by Usage Reminder. */
class AntigravityResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val bundle = intent.getBundleExtra(RESULT_BUNDLE_KEY)
        val result = if (bundle == null) {
            TermuxCommandResult.Failed("Termux returned no command result.", transient = true)
        } else {
            val errCode = bundle.getInt(RESULT_ERR_KEY, -1)
            val errMsg = bundle.getString(RESULT_ERRMSG_KEY).orEmpty()
            if (errCode != -1) {
                val lower = errMsg.lowercase()
                val message = when {
                    "allow-external-apps" in lower || "allow-external-app" in lower ->
                        "Termux blocked external commands. Run the RUN_COMMAND setup block in Step 4 of the Google Antigravity screen (it sets allow-external-apps=true in ~/.termux/termux.properties), reopen Termux, then try again."

                    else -> {
                        val detail = errMsg.trim().takeIf { it.isNotEmpty() }?.take(200)
                        if (detail != null) {
                            "Termux couldn't run the command: $detail"
                        } else {
                            "Termux couldn't run the command."
                        }
                    }
                }
                TermuxCommandResult.Failed(message = message, transient = true)
            } else {
                TermuxCommandResult.Completed(
                    stdout = bundle.getString(RESULT_STDOUT_KEY).orEmpty(),
                    stderr = bundle.getString(RESULT_STDERR_KEY).orEmpty(),
                    exitCode = bundle.getInt(RESULT_EXIT_CODE_KEY, -1),
                )
            }
        }
        AntigravityCliClient.completeRequest(requestId, result)
    }

    companion object {
        const val ACTION_RESULT = "com.vizzy.usagereminder.action.TERMUX_RESULT"
        const val EXTRA_REQUEST_ID = "request_id"
        private const val RESULT_BUNDLE_KEY = "result"
        private const val RESULT_STDOUT_KEY = "stdout"
        private const val RESULT_STDERR_KEY = "stderr"
        private const val RESULT_EXIT_CODE_KEY = "exitCode"
        private const val RESULT_ERR_KEY = "err"
        private const val RESULT_ERRMSG_KEY = "errmsg"
    }
}
