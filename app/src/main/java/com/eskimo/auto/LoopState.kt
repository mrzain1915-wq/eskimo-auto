package com.eskimo.auto

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live loop state shared between MainActivity and EskimoAutoService.
 * The service updates it; the UI observes it. No IPC needed — both run
 * in the same app process.
 *
 * Start/Stop commands travel as explicit broadcasts (the service is an
 * AccessibilityService and cannot be started with startService by the
 * app — only the system binds it — so MainActivity sends a broadcast
 * the service listens for).
 */
object LoopState {
    const val ACTION_START_LOOP = "com.eskimo.auto.START_LOOP"
    const val ACTION_STOP_LOOP = "com.eskimo.auto.STOP_LOOP"

    data class Status(
        val running: Boolean = false,
        val serviceConnected: Boolean = false,
        val loopsDone: Int = 0,
        val currentStep: String = "Idle",
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    fun update(transform: (Status) -> Status) {
        _status.value = transform(_status.value)
    }

    fun setStep(step: String) = update { it.copy(currentStep = step) }

    fun setRunning(running: Boolean) = update { it.copy(running = running) }

    fun setServiceConnected(connected: Boolean) =
        update { it.copy(serviceConnected = connected) }

    fun incrementLoops() = update { it.copy(loopsDone = it.loopsDone + 1) }
}
