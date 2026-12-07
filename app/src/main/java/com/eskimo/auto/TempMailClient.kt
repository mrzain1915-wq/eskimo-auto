package com.eskimo.auto

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Guerrilla Mail API client (https://api.guerrillamail.com).
 *
 * Verified live 2026-12-07 from this machine:
 *   create GET /ajax.php?f=get_email_address&lang=en
 *          -> { "email_addr": "rjoorwvc@guerrillamailblock.com",
 *               "sid_token": "ok89rprioegr7h57kqjto3dova", "alias": "..." }
 *   read   GET /ajax.php?f=check_email&seq=0&sid_token=<sid_token>
 *          -> { "list": [ { "mail_from": "...", "mail_subject": "...",
 *                           "mail_body": "...", "mail_id": 1, ... } ], ... }
 *          (the list items already carry the full mail_body, so no
 *          separate fetch_email call is needed)
 *
 * No account, no signup, no API key — a fresh disposable inbox is
 * created with one GET. Emails are kept for 1 hour, which is far more
 * than the signup-code wait. This replaced TempMail.lol v2, whose
 * signup verification code never arrived in Gmail even after a
 * re-submission (2026-12-07).
 */
class TempMailClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val http: OkHttpClient = defaultClient(),
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.guerrillamail.com/ajax.php"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    data class Inbox(val address: String, val token: String)

    data class Email(
        val from: String,
        val subject: String,
        val body: String,
        val date: Long,
    )

    data class InboxState(val emails: List<Email>, val expired: Boolean)

    /** Any API failure (network, bad response, server error, ...). */
    class ApiException(val status: Int, message: String) : Exception(message)

    private val gson = Gson()

    private data class CreateInboxResponse(
        @SerializedName("email_addr") val emailAddr: String?,
        @SerializedName("sid_token") val sidToken: String?,
    )

    private data class CheckEmailResponse(
        @SerializedName("list") val list: List<GuerrillaEmail>?,
    )

    private data class GuerrillaEmail(
        @SerializedName("mail_from") val mailFrom: String?,
        @SerializedName("mail_subject") val mailSubject: String?,
        @SerializedName("mail_body") val mailBody: String?,
        @SerializedName("mail_timestamp") val mailTimestamp: Long?,
    )

    /** Creates a fresh temp inbox. Returns its address and session token. */
    fun createInbox(): Inbox {
        val request = Request.Builder()
            .url("$baseUrl?f=get_email_address&lang=en")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, "HTTP ${response.code}: $body")
            val parsed = try {
                gson.fromJson(body, CreateInboxResponse::class.java)
            } catch (e: JsonSyntaxException) {
                throw ApiException(response.code, "Bad create-inbox response: $body")
            }
            val address = parsed.emailAddr
            val token = parsed.sidToken
            if (address.isNullOrBlank() || token.isNullOrBlank()) {
                throw ApiException(response.code, "Create-inbox returned no address/token: $body")
            }
            return Inbox(address, token)
        }
    }

    /** Reads the inbox once. Returns the emails (expired is always false). */
    fun getInbox(token: String): InboxState {
        val request = Request.Builder()
            .url("$baseUrl?f=check_email&seq=0&sid_token=$token")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, "HTTP ${response.code}: $body")
            val parsed = try {
                gson.fromJson(body, CheckEmailResponse::class.java)
            } catch (e: JsonSyntaxException) {
                throw ApiException(response.code, "Bad inbox response: $body")
            }
            val emails = (parsed.list ?: emptyList()).map {
                Email(
                    from = it.mailFrom.orEmpty(),
                    subject = it.mailSubject.orEmpty(),
                    body = it.mailBody.orEmpty(),
                    date = (it.mailTimestamp ?: 0L) * 1000L,
                )
            }
            return InboxState(emails, false)
        }
    }

    /**
     * Polls the inbox until a verification code appears or [timeoutMs]
     * runs out. Returns the code or null. Guerrilla Mail's own welcome
     * email is skipped — it never carries a code.
     */
    suspend fun waitForCode(
        token: String,
        timeoutMs: Long = 120_000L,
        pollMs: Long = 10_000L,
    ): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = try {
                getInbox(token)
            } catch (e: Exception) {
                AppLog.e("TempMail poll failed: ${e.message}")
                null
            }
            if (state != null) {
                for (email in state.emails) {
                    if (email.from.contains("guerrillamail.com", ignoreCase = true)) continue
                    val code = CodeExtractor.extractCode("${email.subject}\n${email.body}")
                    if (code != null) {
                        AppLog.i("Verification code found in email from ${email.from}.")
                        return code
                    }
                }
            }
            val remaining = deadline - System.currentTimeMillis()
            if (remaining > 0) delay(minOf(pollMs, remaining))
        }
        return null
    }
}
