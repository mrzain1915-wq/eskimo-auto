package com.eskimo.auto

/**
 * One temp-mail backend behind a common interface, so the loop does not
 * care which provider created the inbox: create an inbox, read it, wait
 * for the verification code. Every provider is keyless — no account, no
 * signup, no API key. A provider whose API needs an account/key is not
 * added at all (see TempMailProviders).
 *
 * The shared data types (Inbox, InboxState, Email, ApiException) live on
 * TempMailClient — the first provider — so existing code and tests keep
 * working unchanged.
 */
interface TempMailProvider {
    /** Stable id, e.g. "guerrilla". Stored in Settings as the preference. */
    val id: String

    /** Name shown in the UI, e.g. "Guerrilla Mail". */
    val displayName: String

    /** Creates a fresh temp inbox. Throws ApiException on any failure. */
    @Throws(TempMailClient.ApiException::class)
    fun createInbox(): TempMailClient.Inbox

    /** Reads the inbox once. */
    fun getInbox(token: String): TempMailClient.InboxState

    /** Polls the inbox until a verification code appears, or null on timeout. */
    suspend fun waitForCode(
        token: String,
        timeoutMs: Long = 120_000L,
        pollMs: Long = 10_000L,
    ): String?
}

/**
 * Guerrilla Mail (https://api.guerrillamail.com) — the only provider with
 * a working keyless API, verified live 2026-12-07 and again 2026-12-09.
 * One GET creates an inbox; the inbox list already carries the full
 * mail body. Mail is kept for 1 hour.
 */
class GuerrillaMailProvider(
    private val client: TempMailClient = TempMailClient(),
) : TempMailProvider {
    override val id: String = "guerrilla"
    override val displayName: String = "Guerrilla Mail"

    override fun createInbox(): TempMailClient.Inbox = client.createInbox()

    override fun getInbox(token: String): TempMailClient.InboxState =
        client.getInbox(token)

    override suspend fun waitForCode(
        token: String,
        timeoutMs: Long,
        pollMs: Long,
    ): String? = client.waitForCode(token, timeoutMs, pollMs)
}

/**
 * The providers the app can use, in fallback order.
 *
 * Checked 2026-12-09 and NOT added — none offers a keyless API:
 * - tempmail.cloud: its web API is account-based (/api/users/...) and the
 *   anonymous mailbox-create call could not be used from this build
 *   environment (request denied by policy — not retried, not worked
 *   around). Do not add it back without a verified keyless create call.
 * - tmaily.com: the inbox endpoint (GET /emails?address=…) returns
 *   HTTP 403 "Access denied" even with browser headers + cookies; the
 *   site gates its inbox behind Cloudflare Turnstile. No plain API.
 * - unlimitmail.com: the documented API needs a logged-in account
 *   (POST /api/createEmail redirects to /login without a session), and
 *   the keyless web flow requires solving an obfuscated proof-of-work +
 *   fingerprint guard (temp-mail-pow.js / temp-mail-guard.js) with a
 *   per-page CSRF token — a deliberate anti-automation defence, not a
 *   public API. Not implemented.
 *
 * When a provider is added here, the Settings picker, the fallback
 * router and the OTP-timeout provider rotation all pick it up with no
 * other code change.
 */
object TempMailProviders {
    val all: List<TempMailProvider> = listOf(
        GuerrillaMailProvider(),
    )

    const val DEFAULT_ID = "guerrilla"

    fun byId(id: String): TempMailProvider =
        all.firstOrNull { it.id == id } ?: all.first()

    /** Id of the next provider after [currentId], or null when there is only one. */
    fun nextIdAfter(currentId: String): String? {
        if (all.size < 2) return null
        val index = all.indexOfFirst { it.id == currentId }.takeIf { it >= 0 } ?: 0
        return all[(index + 1) % all.size].id
    }
}

/**
 * Creates inboxes across providers with automatic fallback: tries the
 * preferred provider first, then the rest in registry order, logging
 * each failure. Throws the last error when every provider fails.
 */
class TempMailRouter(
    private val providers: List<TempMailProvider> = TempMailProviders.all,
) {
    data class ActiveInbox(
        val provider: TempMailProvider,
        val inbox: TempMailClient.Inbox,
    )

    fun createInbox(preferredId: String): ActiveInbox {
        val ordered = providers.sortedBy { if (it.id == preferredId) 0 else 1 }
        var lastError: Exception? = null
        for (provider in ordered) {
            try {
                val inbox = provider.createInbox()
                AppLog.i("Temp inbox created with ${provider.displayName}: ${inbox.address}")
                return ActiveInbox(provider, inbox)
            } catch (e: Exception) {
                AppLog.e(
                    "${provider.displayName} failed to create an inbox " +
                        "(${e.message}) — trying the next provider.",
                )
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("No temp-mail provider is available.")
    }
}
