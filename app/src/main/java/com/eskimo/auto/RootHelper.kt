package com.eskimo.auto

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Root shell helpers. Everything goes through `su -c ...` at runtime;
 * no root framework, no Magisk module, no system modification.
 *
 * The loop needs root for exactly one thing: wiping Eskimo's app data
 * between loops (`pm clear travel.eskimo.esim`) so the next loop starts
 * from a fresh signup screen. It NEVER deletes the Eskimo account:
 * Eskimo permanently bars a phone from signing up again with a
 * referral/gift code after its account is deleted, so account deletion
 * would kill the referral loop.
 */
object RootHelper {
    const val ESKIMO_PACKAGE = "travel.eskimo.esim"

    private data class ShellResult(val exitCode: Int, val output: String)

    private fun runShell(command: String, timeoutMs: Long): ShellResult {
        // `su -c <command>`: runs the command as root, then exits.
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            return ShellResult(-1, "timed out after ${timeoutMs}ms")
        }
        val output = try {
            process.inputStream.bufferedReader().readText()
        } catch (_: Exception) {
            ""
        }
        return ShellResult(process.exitValue(), output.trim())
    }

    /** True when `su` works and reports uid=0. */
    suspend fun hasRoot(): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val result = runShell("id", 10_000L)
            result.exitCode == 0 && result.output.contains("uid=0")
        } catch (e: Exception) {
            AppLog.e("Root check failed: ${e.message}")
            false
        }
    }

    /**
     * Wipes Eskimo's app data (fresh signup screen next launch).
     * Returns true only when `pm clear` reports Success.
     */
    suspend fun clearEskimoData(): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val result = runShell("pm clear $ESKIMO_PACKAGE", 30_000L)
            val ok = result.exitCode == 0 &&
                result.output.contains("Success", ignoreCase = true)
            if (!ok) {
                AppLog.e("pm clear failed (exit=${result.exitCode}): ${result.output}")
            }
            ok
        } catch (e: Exception) {
            AppLog.e("pm clear failed: ${e.message}")
            false
        }
    }
}
