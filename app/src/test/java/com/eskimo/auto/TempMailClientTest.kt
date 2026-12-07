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
 * Guerrilla Mail client tests against a local MockWebServer.
 * No account, no key, no network — the API is keyless.
 */
class TempMailClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: TempMailClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/ajax.php").toString().removeSuffix("/")
        client = TempMailClient(baseUrl = base)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun createInbox_returnsAddressAndToken() {
        server.enqueue(
            MockResponse().setBody(
                """{"email_addr":"rjoorwvc@guerrillamailblock.com","sid_token":"tok-abc","alias":"x"}""",
            ),
        )
        val inbox = client.createInbox()
        assertEquals("rjoorwvc@guerrillamailblock.com", inbox.address)
        assertEquals("tok-abc", inbox.token)

        val request = server.takeRequest()
        assertEquals("/ajax.php?f=get_email_address&lang=en", request.path)
    }

    @Test
    fun createInbox_serverError_throwsApiExceptionWithStatus() {
        server.enqueue(
            MockResponse().setResponseCode(500).setBody("boom"),
        )
        try {
            client.createInbox()
            fail("Expected ApiException")
        } catch (e: TempMailClient.ApiException) {
            assertEquals(500, e.status)
        }
    }

    @Test
    fun getInbox_parsesEmails() {
        server.enqueue(
            MockResponse().setBody(
                """{"list":[{"mail_from":"noreply@eskimo.com","mail_subject":"Your code","mail_body":"Your verification code is 482913.","mail_id":2,"mail_timestamp":1796622841}],"count":"1","email":"x@guerrillamailblock.com"}""",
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
                """{"list":[{"mail_from":"noreply@eskimo.com","mail_subject":"Your verification code","mail_body":"Your code is 482913.","mail_id":2,"mail_timestamp":1796622841}]}""",
            ),
        )
        val code = client.waitForCode("tok-abc", timeoutMs = 5_000L, pollMs = 100L)
        assertEquals("482913", code)
    }

    @Test
    fun waitForCode_skipsWelcomeEmailButFindsCode() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"list":[{"mail_from":"no-reply@guerrillamail.com","mail_subject":"Welcome to Guerrilla Mail","mail_body":"Your disposable email address has been created.","mail_id":1,"mail_timestamp":1796622841},{"mail_from":"noreply@eskimo.com","mail_subject":"Your verification code","mail_body":"Your code is 482913.","mail_id":2,"mail_timestamp":1796622842}]}""",
            ),
        )
        val code = client.waitForCode("tok-abc", timeoutMs = 5_000L, pollMs = 100L)
        assertEquals("482913", code)
    }

    @Test
    fun waitForCode_noCodeWithinTimeout_returnsNull() = runTest {
        repeat(10) {
            server.enqueue(
                MockResponse().setBody("""{"list":[]}"""),
            )
        }
        val code = client.waitForCode("tok-abc", timeoutMs = 350L, pollMs = 100L)
        assertNull(code)
    }
}
