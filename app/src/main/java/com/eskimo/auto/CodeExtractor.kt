package com.eskimo.auto

/**
 * Extracts a verification code from an email subject/body.
 * Pure Kotlin, no Android dependency — covered by unit tests.
 *
 * Eskimo sends a numeric code (usually 4–6 digits). The extractor prefers
 * a number that appears near words like "code", "verification" or "OTP",
 * because email bodies often contain other numbers (order ids, dates,
 * data amounts like "500MB"). If no such hint exists it falls back to the
 * longest standalone digit run.
 */
object CodeExtractor {

    private val digitRun = Regex("(?<!\\d)(\\d{4,6})(?!\\d)")
    private val hintWords = listOf("code", "verification", "verify", "otp", "confirm")

    fun extractCode(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val lower = text.lowercase()

        // 1) Numbers near a hint word (within ~50 chars either side).
        var bestNearHint: String? = null
        for (match in digitRun.findAll(text)) {
            val start = (match.range.first - 50).coerceAtLeast(0)
            val end = (match.range.last + 50).coerceAtMost(text.length - 1)
            val window = lower.substring(start, end + 1)
            if (hintWords.any { window.contains(it) }) {
                // Prefer 6 digits, then 5, then 4.
                val candidate = match.groupValues[1]
                if (bestNearHint == null || candidate.length > bestNearHint.length) {
                    bestNearHint = candidate
                }
            }
        }
        if (bestNearHint != null) return bestNearHint

        // 2) Fallback: longest standalone digit run (6 > 5 > 4).
        return digitRun.findAll(text)
            .map { it.groupValues[1] }
            .maxByOrNull { it.length }
    }
}
