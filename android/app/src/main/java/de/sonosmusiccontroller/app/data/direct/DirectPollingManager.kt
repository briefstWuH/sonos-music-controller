package de.sonosmusiccontroller.app.data.direct

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Vordergrund-bewusster Direct-Poller fuer den aktiven Sonos-Lautsprecher.
 * Pollt alle 1,5 s waehrend der Wiedergabe, alle 5 s im Leerlauf/Pause
 * und pausiert im Hintergrund vollstaendig.
 */
class DirectPollingManager(
    private val onPollTick: suspend () -> Boolean, // returns true when playing
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private val immediateSignal = Channel<Unit>(Channel.CONFLATED)

    private val _isPolling = MutableStateFlow(false)
    val isPolling: StateFlow<Boolean> = _isPolling.asStateFlow()

    @Volatile
    private var foreground = true

    @Volatile
    private var enabled = false

    fun start() {
        enabled = true
        ensureLoop()
    }

    fun stop() {
        enabled = false
        pollJob?.cancel()
        pollJob = null
        _isPolling.value = false
    }

    fun setForeground(isForeground: Boolean) {
        foreground = isForeground
        if (isForeground && enabled) {
            ensureLoop()
            requestImmediateRefresh()
        } else {
            pollJob?.cancel()
            pollJob = null
            _isPolling.value = false
        }
    }

    fun requestImmediateRefresh() {
        immediateSignal.trySend(Unit)
    }

    private fun ensureLoop() {
        if (!enabled || !foreground) return
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            _isPolling.value = true
            try {
                while (isActive && enabled && foreground) {
                    val isPlaying = runCatching { onPollTick() }.getOrDefault(false)
                    val intervalMs = if (isPlaying) PLAYING_INTERVAL_MS else IDLE_INTERVAL_MS
                    withTimeoutOrNull(intervalMs) {
                        immediateSignal.receive()
                    }
                    // Tiny debounce after action before reading state
                    if (isPlaying) delay(50L)
                }
            } finally {
                _isPolling.value = false
            }
        }
    }

    companion object {
        const val PLAYING_INTERVAL_MS = 1_500L
        const val IDLE_INTERVAL_MS = 5_000L
    }
}
