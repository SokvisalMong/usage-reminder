package com.vizzy.usagereminder.network

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

/** Parameters parsed from an OAuth redirect URL, query string, or pasted code. */
data class OAuthCallbackInput(
    val code: String? = null,
    val state: String? = null,
    val error: String? = null,
    val errorDescription: String? = null,
)

object OAuthCallbackParser {
    fun parse(input: String): OAuthCallbackInput {
        val value = input.trim()
        if (value.isEmpty()) return OAuthCallbackInput()

        parseAsUri(value)?.let { return it }

        if ("code=" in value || "error=" in value) {
            return parseQuery(value.removePrefix("?").removePrefix("#"))
        }

        val hash = value.indexOf('#')
        return if (hash >= 0) {
            OAuthCallbackInput(
                code = value.substring(0, hash).trim().ifEmpty { null },
                state = value.substring(hash + 1).trim().ifEmpty { null },
            )
        } else {
            OAuthCallbackInput(code = value.ifEmpty { null })
        }
    }

    private fun parseAsUri(value: String): OAuthCallbackInput? = try {
        val uri = URI(value)
        uri.rawQuery?.let { parseQuery(it) }
    } catch (_: Exception) {
        null
    }

    private fun parseQuery(rawQuery: String): OAuthCallbackInput {
        var code: String? = null
        var state: String? = null
        var error: String? = null
        var description: String? = null
        for (part in rawQuery.split('&')) {
            val separator = part.indexOf('=')
            if (separator <= 0) continue
            val key = decode(part.substring(0, separator))
            val value = decode(part.substring(separator + 1)).ifBlank { null } ?: continue
            when (key) {
                "code" -> code = value
                "state" -> state = value
                "error" -> error = value
                "error_description" -> description = value
            }
        }
        return OAuthCallbackInput(code = code, state = state, error = error, errorDescription = description)
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: Exception) {
        value
    }
}

/**
 * Minimal HTTP listener for OAuth loopback redirects. Binds loopback only, validates both the
 * callback path and CSRF state before delivering the redirect, and runs on daemon threads.
 * Pure JVM so it can be exercised by unit tests without Android.
 */
class LoopbackOAuthCallbackServer private constructor(
    private val sockets: List<ServerSocket>,
    val redirectUri: String,
    private val callbackPath: String,
    private val expectedState: String,
    private val onCallback: (OAuthCallbackInput) -> Unit,
) {
    private val closed = AtomicBoolean(false)
    private val delivered = AtomicBoolean(false)
    private val threads = mutableListOf<Thread>()

    private fun listen() {
        for (socket in sockets) {
            val thread = Thread({ acceptLoop(socket) }, "oauth-callback-${socket.localPort}")
            thread.isDaemon = true
            threads += thread
            thread.start()
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        for (socket in sockets) {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
        for (thread in threads) thread.interrupt()
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!closed.get()) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            try {
                client.use { handle(it) }
            } catch (_: Exception) {
            }
        }
    }

    private fun handle(client: Socket) {
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(' ', limit = 3)
        val method = parts.getOrNull(0)
        val target = parts.getOrNull(1)
        if (method != "GET" || target.isNullOrEmpty()) {
            respond(client, 405, "Method Not Allowed", "Method not allowed.")
            return
        }
        val queryIndex = target.indexOf('?')
        val path = if (queryIndex >= 0) target.substring(0, queryIndex) else target
        if (path != callbackPath) {
            respond(client, 404, "Not Found", "Not found.")
            return
        }
        val input = if (queryIndex >= 0) {
            OAuthCallbackParser.parse(target.substring(queryIndex + 1))
        } else {
            OAuthCallbackInput()
        }
        if (input.state != expectedState) {
            respond(client, 400, "Bad Request", "Sign-in state did not match. Return to Usage Reminder and try again.")
            return
        }
        val hasError = !input.error.isNullOrBlank()
        if (input.code.isNullOrBlank() && !hasError) {
            respond(client, 400, "Bad Request", "Sign-in response was missing its authorization code.")
            return
        }
        if (!delivered.compareAndSet(false, true)) {
            respond(client, 400, "Bad Request", "This sign-in response was already used.")
            return
        }
        if (hasError) {
            respond(
                client,
                400,
                "Authorization Failed",
                "Authorization failed. You can close this tab and return to Usage Reminder.",
            )
        } else {
            respond(
                client,
                200,
                "OK",
                "Sign-in complete. You can close this tab and return to Usage Reminder.",
            )
        }
        onCallback(input)
    }

    private fun respond(client: Socket, status: Int, reason: String, message: String) {
        val body = ("<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width\"><title>Usage Reminder</title></head>" +
            "<body><p>$message</p></body></html>").toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        val out = client.getOutputStream()
        out.write(header)
        out.write(body)
        out.flush()
    }

    companion object {
        fun start(
            preferredPort: Int,
            callbackPath: String = "/callback",
            expectedState: String,
            onCallback: (OAuthCallbackInput) -> Unit,
        ): LoopbackOAuthCallbackServer {
            val path = if (callbackPath.startsWith("/")) callbackPath else "/$callbackPath"
            val ipv4 = bindLoopback(portCandidates(preferredPort))
                ?: throw IOException("Could not start the local sign-in callback listener.")
            val port = ipv4.localPort
            val sockets = mutableListOf(ipv4)
            try {
                val ipv6 = ServerSocket()
                ipv6.reuseAddress = true
                ipv6.bind(InetSocketAddress(InetAddress.getByName("::1"), port))
                sockets += ipv6
            } catch (_: Exception) {
                // IPv6 loopback is optional; localhost still reaches the IPv4 listener.
            }
            val server = LoopbackOAuthCallbackServer(
                sockets = sockets,
                redirectUri = "http://localhost:$port$path",
                callbackPath = path,
                expectedState = expectedState,
                onCallback = onCallback,
            )
            server.listen()
            return server
        }

        private fun portCandidates(preferredPort: Int): List<Int> =
            if (preferredPort <= 0) listOf(0) else listOf(preferredPort, 0)

        private fun bindLoopback(ports: List<Int>): ServerSocket? {
            for (port in ports.distinct()) {
                val socket = ServerSocket()
                try {
                    socket.reuseAddress = true
                    socket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                    return socket
                } catch (_: Exception) {
                    try {
                        socket.close()
                    } catch (_: Exception) {
                    }
                }
            }
            return null
        }
    }
}
