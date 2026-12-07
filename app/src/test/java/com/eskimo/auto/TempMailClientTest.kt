package com.eskimo.auto

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * TempMail.lol v2 client tests against a local MockWebServer.
 * No real API key, no network — the fake key "test-key" is used.
 */
class TempMailClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: TempMailClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/v2").toString().removeSuffix("/")
        client = TempMailClient(baseUrl = base)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun createInbox_returnsAddressAndToken() {
        server.enqueue(
            MockResponse().setBody("""{"address":"x7k2@tempmail.lol","token":"tok-abc"}"""),
        )
        val inbox = client.createInbox("test-key")
        assertEquals("x7k2@tempmail.lol", inbox.address)
        assertEquals("tok-abc", inbox.token)

        val request = server.takeRequest()
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        assertEquals("/v2/inbox/create", request.path)
    }

    @Test
    fun createInbox_captchaRequired_throwsCaptchaException() {
        server.enqueue(
            MockResponse().setResponseCode(403).setBody(
                """{"error":"captcha_required","message":"Complete a captcha first","captcha_required":true}""",
            ),
        )
        try {
            client.createInbox("test-key")
            fail("Expected CaptchaRequiredException")
        } catch (e: TempMailClient.CaptchaRequiredException) {
            assertTrue(e.message!!.contains("captcha", ignoreCase = true))
        }
    }

    @Test
    fun createInbox_badKey_throwsApiExceptionWithStatus() {
        server.enqueue(
            MockResponse().setResponseCode(401).setBody(
                """{"error":"invalid_api_key","message":"Invalid API key"}""",
            ),
        )
        try {
            client.createInbox("bad-key")
            fail("Expected ApiException")
        } catch (e: TempMailClient.ApiException) {
            assertEquals(401, e.status)
        }
    }

    @Test
    fun getInbox_parsesEmailsAndExpiredFlag() {
        server.enqueue(
            MockResponse().setBody(
                """{"emails":[{"from":"noreply@eskimo.com","subject":"Your code","body":"Your verification code is 482913.","date":1700000000000}],"expired":false}""",
            ),
        )
        val state = client.getInbox("tok-abc")
        assertEquals(false, state.expired)
        assertEquals(1, state.emails.size)
        assertEquals("noreply@eskimo.com", state.emails[0].from)
        assertTrue(state.emails[0].body.contains("482913"))
    }

    @Test
    fun waitForCode_findsCodeInFirstPoll() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"emails":[{"from":"noreply@eskimo.com","subject":"Your verification code","body":"Your code is 482913.","date":1700000000000}],"expired":false}""",
            ),
        )
        val code = client.waitForCode("tok-abc", timeoutMs = 5_000L, pollMs = 100L)
        assertEquals("482913", code)
    }

    @Test
    fun waitForCode_expiredInbox_returnsNull() = runTest {
        server.enqueue(
            MockResponse().setBody("""{"emails":[],"expired":true}"""),
        )
        val code = client.waitForCode("tok-abc", timeoutMs = 5_000L, pollMs = 100L)
        assertNull(code)
    }

    @Test
    fun waitForCode_noCodeWithinTimeout_returnsNull() = runTest {
        repeat(10) {
            server.enqueue(
                MockResponse().setBody("""{"emails":[],"expired":false}"""),
            )
        }
        val code = client.waitForCode("tok-abc", timeoutMs = 350L, pollMs = 100L)
        assertNull(code)
    }
}
