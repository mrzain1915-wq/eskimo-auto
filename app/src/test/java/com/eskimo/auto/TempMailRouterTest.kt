package com.eskimo.auto

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * TempMailRouter fallback tests against local MockWebServers.
 * No account, no key, no network — the providers are keyless.
 */
class TempMailRouterTest {

    private lateinit var server: MockWebServer
    private lateinit var server2: MockWebServer

    /** A provider that always fails to create an inbox. */
    private class FailingProvider : TempMailProvider {
        override val id = "failing"
        override val displayName = "Failing Provider"

        override fun createInbox(): TempMailClient.Inbox =
            throw TempMailClient.ApiException(500, "boom")

        override fun getInbox(token: String): TempMailClient.InboxState =
            throw TempMailClient.ApiException(500, "boom")

        override suspend fun waitForCode(
            token: String,
            timeoutMs: Long,
            pollMs: Long,
        ): String? = null
    }

    /** A Guerrilla-backed provider with a custom id (for ordering tests). */
    private class NamedGuerrillaProvider(
        override val id: String,
        client: TempMailClient,
    ) : TempMailProvider by GuerrillaMailProvider(client) {
        override val displayName: String = "Guerrilla ($id)"
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        server2 = MockWebServer()
        server2.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        server2.shutdown()
    }

    private fun guerrillaOn(s: MockWebServer, id: String = "guerrilla"): TempMailProvider {
        val base = s.url("/ajax.php").toString().removeSuffix("/")
        return NamedGuerrillaProvider(id, TempMailClient(baseUrl = base))
    }

    @Test
    fun createInbox_fallsBackToNextProviderOnFailure() {
        val guerrilla = guerrillaOn(server)
        server.enqueue(
            MockResponse().setBody(
                """{"email_addr":"a@guerrillamailblock.com","sid_token":"tok-1","alias":"x"}""",
            ),
        )
        val router = TempMailRouter(listOf(FailingProvider(), guerrilla))
        val active = router.createInbox("failing")
        assertEquals("guerrilla", active.provider.id)
        assertEquals("a@guerrillamailblock.com", active.inbox.address)
    }

    @Test
    fun createInbox_prefersSelectedProvider() {
        val first = guerrillaOn(server, "first")
        val second = guerrillaOn(server2, "second")
        server2.enqueue(
            MockResponse().setBody(
                """{"email_addr":"b@guerrillamailblock.com","sid_token":"tok-2","alias":"y"}""",
            ),
        )
        val router = TempMailRouter(listOf(first, second))
        val active = router.createInbox("second")
        assertEquals("second", active.provider.id)
        assertEquals("b@guerrillamailblock.com", active.inbox.address)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun createInbox_allFail_throwsLastError() {
        val router = TempMailRouter(listOf(FailingProvider()))
        try {
            router.createInbox("failing")
            fail("Expected ApiException")
        } catch (e: TempMailClient.ApiException) {
            assertEquals(500, e.status)
        }
    }

    @Test
    fun nextIdAfter_singleProvider_returnsNull() {
        assertEquals(null, TempMailProviders.nextIdAfter("guerrilla"))
    }
}
