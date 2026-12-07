package com.eskimo.auto

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * TempMail.lol API v2 client.
 *
 * Verified against the official client source and a live error response:
 *   base   https://api.tempmail.lol/v2
 *   create POST /inbox/create, header `Authorization: Bearer <API_KEY>`
 *          -> { "address": "...", "token": "..." }
 *   read   GET  /inbox?token=<token>
 *          -> { "emails": [ {from, subject, body, html, date, ...} ], "expired": false }
 *
 * Inboxes expire 30 minutes after the last check, hard limit 1 hour
 * (free tier). Since 26 Nov 2026 an account/API key is REQUIRED even on
 * the free tier — the old anonymous no-key access is closed.
 *
 * The error response also carried "captcha_required": true, so inbox
 * creation may demand a captcha. That case is surfaced explicitly
 * ([CaptchaRequiredException]) and shown in the app log instead of
 * failing silently.
 *
 * The API key is passed in by the caller (read from Settings) — it is
 * never stored in this class and never hardcoded anywhere in the app.
 */
class TempMailClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val http: OkHttpClient = defaultClient(),
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.tempmail.lol/v2"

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

    /** TempMail wants a human captcha before this key can create inboxes. */
    class CaptchaRequiredException(message: String) : Exception(message)

    /** Any other API failure (bad key, rate limit, server error, ...). */
    class ApiException(val status: Int, message: String) : Exception(message)

    private val gson = Gson()

    private data class CreateInboxResponse(
        @SerializedName("address") val address: String?,
        @SerializedName("token") val token: String?,
    )

    private data class InboxResponse(
        @SerializedName("emails") val emails: List<EmailResponse>?,
        @SerializedName("expired") val expired: Boolean?,
    )

    private data class EmailResponse(
        @SerializedName("from") val from: String?,
        @SerializedName("subject") val subject: String?,
        @SerializedName("body") val body: String?,
        @SerializedName("date") val date: Long?,
    )

    private data class ErrorResponse(
        @SerializedName("error") val error: String?,
        @SerializedName("message") val message: String?,
        @SerializedName("captcha_required") val captchaRequired: Boolean?,
    )

    private fun parseError(body: String, status: Int): Exception {
        return try {
            val err = gson.fromJson(body, ErrorResponse::class.java)
            if (err.captchaRequired == true) {
                CaptchaRequiredException(
                    "TempMail needs a captcha for this key (${err.message ?: err.error ?: "captcha_required"}). " +
                        "Open tempmail.lol once in a browser, complete the captcha, then try again.",
                )
            } else {
                ApiException(status, err.message ?: err.error ?: "HTTP $status")
            }
        } catch (_: JsonSyntaxException) {
            ApiException(status, "HTTP $status: $body")
        }
    }

    /** Creates a fresh temp inbox. Returns its address and token. */
    fun createInbox(apiKey: String): Inbox {
        val request = Request.Builder()
            .url("$baseUrl/inbox/create")
            .header("Authorization", "Bearer $apiKey")
            .post(ByteArray(0).toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw parseError(body, response.code)
            val parsed = try {
                gson.fromJson(body, CreateInboxResponse::class.java)
            } catch (e: JsonSyntaxException) {
                throw ApiException(response.code, "Bad create-inbox response: $body")
            }
            val address = parsed.address
            val token = parsed.token
            if (address.isNullOrBlank() || token.isNullOrBlank()) {
                throw ApiException(response.code, "Create-inbox returned no address/token: $body")
            }
            return Inbox(address, token)
        }
    }

    /** Reads the inbox once. Returns the emails and whether it expired. */
    fun getInbox(token: String): InboxState {
        val request = Request.Builder()
            .url("$baseUrl/inbox?token=$token")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw parseError(body, response.code)
            val parsed = try {
                gson.fromJson(body, InboxResponse::class.java)
            } catch (e: JsonSyntaxException) {
                throw ApiException(response.code, "Bad inbox response: $body")
            }
            val emails = (parsed.emails ?: emptyList()).map {
                Email(
                    from = it.from.orEmpty(),
                    subject = it.subject.orEmpty(),
                    body = it.body.orEmpty(),
                    date = it.date ?: 0L,
                )
            }
            return InboxState(emails, parsed.expired == true)
        }
    }

    /**
     * Polls the inbox until a verification code appears, the inbox
     * expires, or [timeoutMs] runs out. Returns the code or null.
     * Every poll counts as a "check", which also refreshes the inbox's
     * 30-minute expiry window.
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
                if (state.expired) {
                    AppLog.e("TempMail inbox expired before the code arrived.")
                    return null
                }
                for (email in state.emails) {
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
