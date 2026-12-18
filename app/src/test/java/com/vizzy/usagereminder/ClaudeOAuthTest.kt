package com.vizzy.usagereminder

import com.vizzy.usagereminder.network.ClaudeOAuth
import com.vizzy.usagereminder.network.ClaudeOAuthFlow
import com.vizzy.usagereminder.network.LoopbackOAuthCallbackServer
import com.vizzy.usagereminder.network.OAuthCallbackParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ClaudeOAuthTest {
    @Test
    fun generatesPkceVerifierAndMatchingS256Challenge() {
        val pkce = ClaudeOAuth.generatePkce()

        assertEquals(128, pkce.verifier.length)
        val expected = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(pkce.verifier.toByteArray(Charsets.US_ASCII)),
        )
        assertEquals(expected, pkce.challenge)
    }

    @Test
    fun buildsClaudeAuthorizeUrlWithPkceAndScopes() {
        val url = URI(
            ClaudeOAuth.buildAuthorizeUrl(
                redirectUri = "http://localhost:54545/callback",
                state = "state-123",
                codeChallenge = "challenge-456",
            ),
        )

        assertEquals("https", url.scheme)
        assertEquals("claude.ai", url.host)
        assertEquals("/oauth/authorize", url.path)
        val query = parseQuery(url.rawQuery)
        assertEquals("9d1c250a-e61b-44d9-88ed-5944d1962f5e", query["client_id"])
        assertEquals("code", query["response_type"])
        assertEquals("http://localhost:54545/callback", query["redirect_uri"])
        assertEquals(
            "org:create_api_key user:profile user:inference user:sessions:claude_code " +
                "user:mcp_servers user:file_upload",
            query["scope"],
        )
        assertEquals("challenge-456", query["code_challenge"])
        assertEquals("S256", query["code_challenge_method"])
        assertEquals("state-123", query["state"])
        assertEquals("true", query["code"])
    }

    @Test
    fun parsesRedirectUrlsQueryStringsRawCodesAndErrors() {
        val url = OAuthCallbackParser.parse(
            "http://localhost:54545/callback?code=abc-123&state=state-9",
        )
        assertEquals("abc-123", url.code)
        assertEquals("state-9", url.state)
        assertNull(url.error)

        val query = OAuthCallbackParser.parse("?code=abc&state=s")
        assertEquals("abc", query.code)
        assertEquals("s", query.state)

        val raw = OAuthCallbackParser.parse("raw-code#frag-state")
        assertEquals("raw-code", raw.code)
        assertEquals("frag-state", raw.state)

        val rawOnly = OAuthCallbackParser.parse("just-a-code")
        assertEquals("just-a-code", rawOnly.code)
        assertNull(rawOnly.state)

        val error = OAuthCallbackParser.parse(
            "http://localhost:54545/callback?error=access_denied&error_description=User+denied&state=s",
        )
        assertEquals("access_denied", error.error)
        assertEquals("User denied", error.errorDescription)
        assertEquals("s", error.state)
        assertNull(OAuthCallbackParser.parse("   ").code)
    }

    @Test
    fun loopbackServerDeliversOnlyMatchingState() {
        val received = AtomicReference<String?>()
        val latch = CountDownLatch(1)
        val server = LoopbackOAuthCallbackServer.start(
            preferredPort = 0,
            expectedState = "expected-state",
        ) { input ->
            received.set(input.code)
            latch.countDown()
        }
        try {
            val port = URI(server.redirectUri).port

            val rejected = request(port, "/callback?code=ignored&state=wrong-state")
            assertTrue(rejected.startsWith("HTTP/1.1 400"))
            assertFalse(latch.await(150, TimeUnit.MILLISECONDS))

            val accepted = request(port, "/callback?code=good-code&state=expected-state")
            assertTrue(accepted.startsWith("HTTP/1.1 200"))
            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("good-code", received.get())
        } finally {
            server.close()
        }
    }

    @Test
    fun flowAcceptsManualCodeWithStateAndRejectsMismatch() = runBlocking {
        val flow = ClaudeOAuthFlow.start(preferredPort = 0)
        try {
            assertNotNull(flow.submitManualInput("code#wrong-state"))
            assertNotNull(flow.submitManualInput("   "))
            assertNull(flow.submitManualInput("manual-code#${flow.state}"))
            assertEquals("manual-code", flow.awaitCode(timeoutMs = 1_000))
        } finally {
            flow.cancel()
        }
    }

    private fun parseQuery(rawQuery: String): Map<String, String> =
        rawQuery.split('&').associate { part ->
            val separator = part.indexOf('=')
            URLDecoder.decode(part.substring(0, separator), "UTF-8") to
                URLDecoder.decode(part.substring(separator + 1), "UTF-8")
        }

    private fun request(port: Int, path: String): String {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 2_000
            socket.getOutputStream().write("GET $path HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
            socket.getOutputStream().flush()
            return socket.getInputStream().bufferedReader().readLine().orEmpty()
        }
    }
}
