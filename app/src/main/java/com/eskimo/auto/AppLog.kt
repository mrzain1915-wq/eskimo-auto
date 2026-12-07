package com.eskimo.auto

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Thread-safe log shared by the UI and the AccessibilityService.
 * Lines are shown live in MainActivity AND appended to a file
 * (eskimo-auto.log in the app's files dir) so John can send the log
 * when a signup screen does not match and the loop stops.
 */
object AppLog {
    private const val MAX_LINES = 400
    private const val MAX_FILE_BYTES = 512L * 1024L

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        if (logFile != null) return
        val file = File(context.filesDir, "eskimo-auto.log")
        if (file.exists() && file.length() > MAX_FILE_BYTES) {
            // Keep the file bounded: drop it and start fresh.
            file.delete()
        }
        logFile = file
    }

    fun logFilePath(): String? = logFile?.absolutePath

    fun clear() {
        _lines.value = emptyList()
        logFile?.delete()
    }

    fun i(message: String) = add("INFO", message)

    fun e(message: String) = add("ERROR", message)

    private fun add(level: String, message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = "[$time] $level: $message"
        val updated = (_lines.value + line).takeLast(MAX_LINES)
        _lines.value = updated
        try {
            logFile?.appendText(line + "\n")
        } catch (_: Exception) {
            // Logging must never crash the loop.
        }
    }
}
